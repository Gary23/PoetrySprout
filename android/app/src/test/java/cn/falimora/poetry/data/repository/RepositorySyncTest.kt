package cn.falimora.poetry.data.repository

import android.net.Uri
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.AvatarStorage
import cn.falimora.poetry.data.local.NicknameValidation
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.ReviewLogEntity
import cn.falimora.poetry.data.local.SavedAvatar
import cn.falimora.poetry.data.remote.CloudAuthStore
import cn.falimora.poetry.data.remote.CloudAuthTokens
import cn.falimora.poetry.data.remote.CloudSyncClient
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

private class FakeAuthStore(
    initial: CloudAuthTokens = CloudAuthTokens("acc_token", "ref_token", "parent@example.com")
) : CloudAuthStore {
    private var tokens = initial
    override fun read(): CloudAuthTokens = tokens
    override fun saveLogin(accessToken: String, refreshToken: String, email: String) {
        tokens = CloudAuthTokens(accessToken, refreshToken, email)
    }
    override fun saveTokens(accessToken: String, refreshToken: String) {
        tokens = tokens.copy(accessToken = accessToken, refreshToken = refreshToken)
    }
    override fun clear() {
        tokens = CloudAuthTokens(null, null, null)
    }
}

private class FakeSyncLocalStore(initialSettings: AppSettingsEntity = AppSettingsEntity()) : SyncLocalStore {
    var settings: AppSettingsEntity = initialSettings
    val poems = mutableListOf<PoemEntity>()
    val logs = mutableListOf<ReviewLogEntity>()

    override suspend fun getSettings(): AppSettingsEntity = settings
    override suspend fun saveSettings(settings: AppSettingsEntity) {
        this.settings = settings
    }
    override suspend fun getAllActivePoems(): List<PoemEntity> = poems.filter { it.deletedAtMs == null }
    override suspend fun getUnsyncedLogs(): List<ReviewLogEntity> = logs.filter { !it.synced && it.revertedAtMs == null }
    override suspend fun markLogsSynced(clientEventIds: List<String>) {
        val set = clientEventIds.toSet()
        for (i in logs.indices) {
            if (logs[i].clientEventId in set) logs[i] = logs[i].copy(synced = true)
        }
    }
    override suspend fun getPendingPoemIds(): List<String> = emptyList()
    override suspend fun upsertPoems(poems: List<PoemEntity>) {
        poems.forEach { p ->
            this.poems.removeAll { it.id == p.id }
            this.poems.add(p)
        }
    }
    override suspend fun getAllClientEventIds(): List<String> = logs.map { it.clientEventId }
    override suspend fun upsertLogs(logs: List<ReviewLogEntity>) {
        this.logs.addAll(logs)
    }
    override suspend fun markLogReverted(clientEventId: String, revertedAtMs: Long) {
        for (i in logs.indices) {
            if (logs[i].clientEventId == clientEventId) logs[i] = logs[i].copy(revertedAtMs = revertedAtMs)
        }
    }
    override suspend fun <T> inTransaction(block: suspend () -> T): T = block()
}

private class FakeAvatarStorage : AvatarStorage {
    val files = linkedMapOf<String, ByteArray>()

    fun putFake(path: String, bytes: ByteArray): SavedAvatar {
        files[path] = bytes
        return SavedAvatar(path, sha256(bytes))
    }

    override suspend fun saveFromPickedUri(uri: Uri): Result<SavedAvatar> =
        Result.failure(UnsupportedOperationException("unused in JVM test"))

    override suspend fun saveRemoteBytes(bytes: ByteArray, expectedSha256: String?): SavedAvatar? {
        val sha = sha256(bytes)
        if (expectedSha256 != null && sha != expectedSha256) return null
        val path = "avatars/child_avatar_${sha.take(12)}.jpg"
        files[path] = bytes
        return SavedAvatar(path, sha)
    }

    override fun readBytes(relativePath: String?): ByteArray? = relativePath?.let { files[it] }

    override fun resolveFile(relativePath: String?): File? =
        if (relativePath != null && files.containsKey(relativePath)) File("/virtual/$relativePath") else null

    override fun deleteAvatarFile(relativePath: String?) {
        if (relativePath != null) files.remove(relativePath)
    }

    override fun cleanupUnusedFiles(keepRelativePath: String?) {
        val keys = files.keys.toList()
        for (k in keys) {
            if (k != keepRelativePath) files.remove(k)
        }
    }

    companion object {
        fun sha256(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

class RepositorySyncTest {

    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private var nowClock = 1_766_656_800_000L

    private fun mockClient(authStore: FakeAuthStore = FakeAuthStore(), handler: (Request, String) -> Response): CloudSyncClient {
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                handler(req, buf.readUtf8())
            })
            .build()
        return CloudSyncClient(authStore, http)
    }

    private fun jsonResp(req: Request, code: Int, json: String): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("HTTP $code")
            .body(json.toResponseBody(jsonType))
            .build()

    @Test
    fun updateSyncedSettings_clampsBounds_andPreventsPullOverwrite() = runBlocking {
        val store = FakeSyncLocalStore(
            AppSettingsEntity(
                serverBaseUrl = "https://mock.poetry.local/poetry",
                dailyReviewCap = 6,
                targetRetention = 0.93
            )
        )
        val avatars = FakeAvatarStorage()
        var pushedSettings = false

        val client = mockClient { req, body ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> {
                    pushedSettings = body.contains("\"dailyReviewCap\":15") && body.contains("\"targetRetention\":0.9")
                    jsonResp(
                        req,
                        200,
                        """{"appliedPoemsCount":0,"appliedEventsCount":0,"settingsResult":{"applied":true,"reason":"APPLIED","revision":1}}"""
                    )
                }
                "/poetry/api/v1/sync/pull" -> {
                    // 即使 pull 返回旧设置也必须以 push 后新 revision=1 或服务端返回为准，此处模拟推送已生效后返回新值
                    jsonResp(
                        req,
                        200,
                        """{"serverTime":"2026-12-25T10:00:00.000Z","settings":{"dailyReviewCap":15,"targetRetention":0.9,"revision":1},"poems":[],"reviewLogs":[]}"""
                    )
                }
                else -> jsonResp(req, 404, "{}")
            }
        }

        val engine = PoetrySyncEngine(store, client, avatars) { ++nowClock }
        // 越界值应被钳位兜底
        engine.updateSyncedSettings { it.copy(dailyReviewCap = 99, targetRetention = 0.90) }
        assertTrue(store.settings.settingsDirty)
        assertEquals(15, store.settings.dailyReviewCap)
        assertEquals(0.90, store.settings.targetRetention, 1e-6)

        // 修改 serverBaseUrl 不置脏
        engine.updateServerBaseUrl("https://mock.poetry.local/poetry/")
        assertFalse(store.settings.profileDirty)

        val res = engine.syncNow()
        assertTrue(res.ok)
        assertTrue(pushedSettings)
        assertFalse(store.settings.settingsDirty)
        assertEquals(1, store.settings.settingsBaseRevision)
        assertEquals(15, store.settings.dailyReviewCap)
        assertEquals(0.90, store.settings.targetRetention, 1e-6)
    }

    @Test
    fun legacyServerFallback_usesPatchSettings_whenPushOmitsSettingsResult() = runBlocking {
        val store = FakeSyncLocalStore(
            AppSettingsEntity(
                serverBaseUrl = "https://mock.poetry.local/poetry",
                dailyReviewCap = 6
            )
        )
        var patchCalled = false
        val client = mockClient { req, body ->
            when {
                req.url.encodedPath == "/poetry/api/v1/sync/push" ->
                    jsonResp(req, 200, """{"appliedPoemsCount":0,"appliedEventsCount":0}""")
                req.url.encodedPath == "/poetry/api/v1/settings" && req.method == "PATCH" -> {
                    patchCalled = body.contains("\"dailyReviewCap\":8")
                    jsonResp(req, 200, """{"dailyReviewCap":8}""")
                }
                req.url.encodedPath == "/poetry/api/v1/sync/pull" ->
                    jsonResp(req, 200, """{"serverTime":"2026-12-25T10:00:00.000Z","settings":{"dailyReviewCap":8},"poems":[],"reviewLogs":[]}""")
                else -> jsonResp(req, 404, "{}")
            }
        }
        val engine = PoetrySyncEngine(store, client, FakeAvatarStorage()) { ++nowClock }
        engine.updateSyncedSettings { it.copy(dailyReviewCap = 8) }

        val res = engine.syncNow()
        assertTrue(res.ok)
        assertTrue(patchCalled)
        assertFalse(store.settings.settingsDirty)
        assertEquals(8, store.settings.dailyReviewCap)
    }

    @Test
    fun inFlightEdit_preservesDirtyFlag_andSkipsPullOverwrite() = runBlocking {
        val store = FakeSyncLocalStore(
            AppSettingsEntity(serverBaseUrl = "https://mock.poetry.local/poetry", dailyReviewCap = 6)
        )
        val avatars = FakeAvatarStorage()
        lateinit var engine: PoetrySyncEngine
        val client = mockClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> {
                    // 模拟推送飞行途中用户在本地又改了一次 dailyReviewCap = 12
                    runBlocking { engine.updateSyncedSettings { it.copy(dailyReviewCap = 12) } }
                    jsonResp(
                        req,
                        200,
                        """{"appliedPoemsCount":0,"appliedEventsCount":0,"settingsResult":{"applied":true,"revision":1}}"""
                    )
                }
                "/poetry/api/v1/sync/pull" ->
                    jsonResp(req, 200, """{"serverTime":"2026-12-25T10:00:00.000Z","settings":{"dailyReviewCap":7,"revision":1},"poems":[],"reviewLogs":[]}""")
                else -> jsonResp(req, 404, "{}")
            }
        }
        engine = PoetrySyncEngine(store, client, avatars) { ++nowClock }
        engine.updateSyncedSettings { it.copy(dailyReviewCap = 7) }

        val res = engine.syncNow()
        assertTrue(res.ok)
        assertTrue(store.settings.settingsDirty)
        assertEquals(12, store.settings.dailyReviewCap)
    }

    @Test
    fun avatarConflict_downloadsServerAvatar_andClearsDirty() = runBlocking {
        val avatars = FakeAvatarStorage()
        val localSaved = avatars.putFake("avatars/local.jpg", byteArrayOf(1, 2, 3))
        val serverBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 9, 9)
        val serverSha = FakeAvatarStorage.sha256(serverBytes)

        val store = FakeSyncLocalStore(
            AppSettingsEntity(
                serverBaseUrl = "https://mock.poetry.local/poetry",
                avatarLocalPath = localSaved.relativePath,
                avatarSha256 = localSaved.sha256,
                avatarDirty = true,
                avatarUpdatedAtMs = 100L,
                avatarBaseRevision = 1
            )
        )
        val client = mockClient { req, _ ->
            when {
                req.url.encodedPath == "/poetry/api/v1/sync/push" ->
                    jsonResp(req, 200, """{"appliedPoemsCount":0,"appliedEventsCount":0}""")
                req.url.encodedPath == "/poetry/api/v1/profile/avatar" && req.method == "PUT" ->
                    jsonResp(req, 200, """{"ok":true,"applied":false,"reason":"CONFLICT_SERVER_NEWER","avatarSha256":"$serverSha","avatarRevision":5}""")
                req.url.encodedPath == "/poetry/api/v1/profile/avatar" && req.method == "GET" ->
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("ETag", "\"$serverSha\"")
                        .body(serverBytes.toResponseBody("image/jpeg".toMediaType()))
                        .build()
                req.url.encodedPath == "/poetry/api/v1/sync/pull" ->
                    jsonResp(req, 200, """{"serverTime":"2026-12-25T10:00:00.000Z","profile":{"nickname":"乐乐","avatarSha256":"$serverSha","avatarRevision":5},"poems":[],"reviewLogs":[]}""")
                else -> jsonResp(req, 404, "{}")
            }
        }
        val engine = PoetrySyncEngine(store, client, avatars) { ++nowClock }
        val res = engine.syncNow()
        assertTrue(res.ok)
        assertFalse(store.settings.avatarDirty)
        assertEquals(serverSha, store.settings.avatarSha256)
        assertEquals(5, store.settings.avatarBaseRevision)
        assertFalse(avatars.files.containsKey("avatars/local.jpg"))
        assertTrue(avatars.files.containsKey(store.settings.avatarLocalPath))
    }

    @Test
    fun remoteDeletedAvatar_inPull_clearsLocalWithoutGet_and404AlsoClears() = runBlocking {
        val avatars = FakeAvatarStorage()
        val old = avatars.putFake("avatars/old.jpg", byteArrayOf(1, 2, 3, 4))
        val store = FakeSyncLocalStore(
            AppSettingsEntity(
                serverBaseUrl = "https://mock.poetry.local/poetry",
                avatarLocalPath = old.relativePath,
                avatarSha256 = old.sha256,
                avatarDirty = false
            )
        )
        var getCalls = 0
        val client = mockClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> jsonResp(req, 200, """{"appliedPoemsCount":0,"appliedEventsCount":0}""")
                "/poetry/api/v1/profile/avatar" -> {
                    getCalls++
                    jsonResp(req, 404, """{"error":"AVATAR_NOT_FOUND"}""")
                }
                "/poetry/api/v1/sync/pull" ->
                    jsonResp(req, 200, """{"serverTime":"2026-12-25T10:00:00.000Z","profile":{"nickname":"乐乐","avatarSha256":null,"avatarRevision":2},"poems":[],"reviewLogs":[]}""")
                else -> jsonResp(req, 404, "{}")
            }
        }

        val engine = PoetrySyncEngine(store, client, avatars) { ++nowClock }
        val res = engine.syncNow()
        assertTrue(res.ok)
        assertEquals(0, getCalls)
        assertNull(store.settings.avatarLocalPath)
        assertNull(store.settings.avatarSha256)
        assertEquals(2, store.settings.avatarBaseRevision)
        assertTrue(avatars.files.isEmpty())
    }

    @Test
    fun logoutCloud_clearsCursors_whilePreservingLocalProfileAndSettings() = runBlocking {
        val store = FakeSyncLocalStore(
            AppSettingsEntity(
                childNickname = "小哪吒",
                dailyReviewCap = 10,
                lastSyncAtMs = 99999L,
                settingsBaseRevision = 3,
                profileBaseRevision = 2,
                avatarBaseRevision = 4
            )
        )
        val authStore = FakeAuthStore()
        val client = mockClient(authStore) { req, _ -> jsonResp(req, 404, "{}") }
        val engine = PoetrySyncEngine(store, client, FakeAvatarStorage()) { ++nowClock }

        val validRes = engine.updateChildNickname("  小哪吒 ")
        assertTrue(validRes is NicknameValidation.Valid)

        engine.logoutCloud()
        assertNull(authStore.read().accessToken)
        assertNull(store.settings.lastSyncAtMs)
        assertEquals(0, store.settings.settingsBaseRevision)
        assertEquals(0, store.settings.profileBaseRevision)
        assertEquals(0, store.settings.avatarBaseRevision)
        assertEquals("小哪吒", store.settings.childNickname)
        assertEquals(10, store.settings.dailyReviewCap)
    }
}
