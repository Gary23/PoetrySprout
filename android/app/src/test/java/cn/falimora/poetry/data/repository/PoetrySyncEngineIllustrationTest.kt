package cn.falimora.poetry.data.repository

import android.net.Uri
import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.AvatarStorage
import cn.falimora.poetry.data.local.FileIllustrationStorage
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.PoemIllustrationEntity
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

private class IlluFakeAuthStore(
    initial: CloudAuthTokens = CloudAuthTokens("acc", "ref", "parent@example.com")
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

private class IlluFakeLocalStore(initialSettings: AppSettingsEntity = AppSettingsEntity()) : SyncLocalStore {
    var settings: AppSettingsEntity = initialSettings
    val illustrations = linkedMapOf<Pair<String, Int>, PoemIllustrationEntity>()
    var deleteOutsideCallCount = 0

    override suspend fun getSettings(): AppSettingsEntity = settings
    override suspend fun saveSettings(settings: AppSettingsEntity) {
        this.settings = settings
    }
    override suspend fun getAllActivePoems(): List<PoemEntity> = emptyList()
    override suspend fun getUnsyncedLogs(): List<ReviewLogEntity> = emptyList()
    override suspend fun markLogsSynced(clientEventIds: List<String>) {}
    override suspend fun getPendingPoemIds(): List<String> = emptyList()
    override suspend fun upsertPoems(poems: List<PoemEntity>) {}
    override suspend fun getAllClientEventIds(): List<String> = emptyList()
    override suspend fun upsertLogs(logs: List<ReviewLogEntity>) {}
    override suspend fun markLogReverted(clientEventId: String, revertedAtMs: Long) {}
    override suspend fun <T> inTransaction(block: suspend () -> T): T = block()

    override suspend fun getAllIllustrations(): List<PoemIllustrationEntity> =
        illustrations.values.sortedWith(compareBy({ it.presetCode }, { it.sceneIndex }))

    override suspend fun upsertIllustrations(items: List<PoemIllustrationEntity>) {
        items.forEach { illustrations[it.presetCode to it.sceneIndex] = it }
    }

    override suspend fun deleteExcessIllustrationFrames(presetCode: String, frameCount: Int) {
        illustrations.entries.removeIf { it.key.first == presetCode && it.key.second >= frameCount }
    }

    override suspend fun deleteIllustrationsOutsidePresetCodes(activePresetCodes: List<String>) {
        require(activePresetCodes.isNotEmpty()) { "activePresetCodes must not be empty" }
        deleteOutsideCallCount += 1
        val set = activePresetCodes.toSet()
        illustrations.entries.removeIf { it.key.first !in set }
    }

    override suspend fun deleteAllIllustrations() {
        illustrations.clear()
    }
}

private class NoOpAvatarStorage : AvatarStorage {
    override suspend fun saveFromPickedUri(uri: Uri): Result<SavedAvatar> = Result.failure(UnsupportedOperationException())
    override suspend fun saveRemoteBytes(bytes: ByteArray, expectedSha256: String?): SavedAvatar? = null
    override fun readBytes(relativePath: String?): ByteArray? = null
    override fun resolveFile(relativePath: String?): File? = null
    override fun deleteAvatarFile(relativePath: String?) {}
    override fun cleanupUnusedFiles(keepRelativePath: String?) {}
}

class PoetrySyncEngineIllustrationTest {

    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private var nowClock = 1_766_656_800_000L

    private fun mockClient(handler: (Request) -> Response): CloudSyncClient {
        val http = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain -> handler(chain.request()) })
            .build()
        return CloudSyncClient(IlluFakeAuthStore(), http)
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
    fun `syncNow merges manifest preserving unchanged sha and cleaning stale files`() = runBlocking {
        val tmpDir = Files.createTempDirectory("sync-illu-test").toFile()
        try {
            var fakeDiskClock = 1_000_000L
            val storage = FileIllustrationStorage(tmpDir, clockMs = { fakeDiskClock }, isValidImageBytes = { true })

            val b0 = byteArrayOf(1, 2, 3, 4)
            val sha0 = FileIllustrationStorage.sha256Hex(b0)
            val b1Old = byteArrayOf(5, 6, 7, 8)
            val sha1Old = FileIllustrationStorage.sha256Hex(b1Old)
            val sha1New = "a".repeat(64)

            val saved0 = storage.saveRemoteBytes("DBJ-002", 0, b0, sha0, "image/jpeg")!!
            val saved1Old = storage.saveRemoteBytes("DBJ-002", 1, b1Old, sha1Old, "image/jpeg")!!
            storage.unmarkInFlight(saved0.relativePath)
            storage.unmarkInFlight(saved1Old.relativePath)
            fakeDiskClock += 120_000L // 超过 60s 宽限以便验证旧文件被清理

            val store = IlluFakeLocalStore(
                AppSettingsEntity(serverBaseUrl = "https://mock.poetry.local/poetry")
            )
            store.upsertIllustrations(
                listOf(
                    PoemIllustrationEntity("DBJ-002", 0, 0, "远看山有色，", sha0, "image/jpeg", 4, 1600, 900, 1, saved0.relativePath),
                    PoemIllustrationEntity("DBJ-002", 1, 1, "近听水无声。", sha1Old, "image/jpeg", 4, 1600, 900, 1, saved1Old.relativePath),
                    PoemIllustrationEntity("DBJ-003", 0, 0, "鹅，鹅，鹅，", "b".repeat(64), "image/jpeg", 4, 1600, 900, 1, null)
                )
            )

            var manifestCode = 200
            var manifestBody = """
                {
                  "manifestEtag": "etag-v2",
                  "sets": [
                    {
                      "presetCode": "DBJ-002",
                      "manifestVersion": 2,
                      "frames": [
                        {"sceneIndex":0,"lineIndex":0,"captionText":"远看山有色，","sha256":"$sha0","mimeType":"image/jpeg","sizeBytes":4,"width":1600,"height":900},
                        {"sceneIndex":1,"lineIndex":1,"captionText":"近听水无声。","sha256":"$sha1New","mimeType":"image/jpeg","sizeBytes":4,"width":1600,"height":900}
                      ]
                    }
                  ]
                }
            """.trimIndent()

            val client = mockClient { req ->
                when (req.url.encodedPath) {
                    "/poetry/api/v1/sync/push" -> jsonResp(req, 200, """{"appliedPoemsCount":0,"appliedEventsCount":0}""")
                    "/poetry/api/v1/sync/pull" -> jsonResp(req, 200, """{"serverTime":"2026-12-26T00:00:00Z","poems":[],"reviewLogs":[]}""")
                    "/poetry/api/v1/illustrations/manifest" -> jsonResp(req, manifestCode, manifestBody)
                    else -> jsonResp(req, 404, "{}")
                }
            }

            val engine = PoetrySyncEngine(store, client, NoOpAvatarStorage(), storage) { ++nowClock }
            val res = engine.syncNow()
            assertTrue(res.ok)
            assertEquals("etag-v2", store.settings.illustrationManifestEtag)
            assertEquals(2, store.illustrations.size)
            assertEquals(saved0.relativePath, store.illustrations["DBJ-002" to 0]?.localPath)
            assertNull(store.illustrations["DBJ-002" to 1]?.localPath)
            assertNull(store.illustrations["DBJ-003" to 0])
            assertTrue(storage.resolveFile(saved0.relativePath) != null)
            assertNull(storage.resolveFile(saved1Old.relativePath))

            // 模拟切到未部署插画接口的旧服返回 404：应清空本地元数据与 ETag 且 syncNow 仍成功
            manifestCode = 404
            manifestBody = """{"error":"NOT_FOUND"}"""
            val res404 = engine.syncNow()
            assertTrue(res404.ok)
            assertTrue(store.illustrations.isEmpty())
            assertNull(store.settings.illustrationManifestEtag)
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `logoutCloud and updateServerBaseUrl clear local manifest table and etag`() = runBlocking {
        val store = IlluFakeLocalStore(
            AppSettingsEntity(
                serverBaseUrl = "https://a.example/poetry",
                illustrationManifestEtag = "etag-1"
            )
        )
        store.upsertIllustrations(
            listOf(
                PoemIllustrationEntity("DBJ-001", 0, 0, "江南可采莲，", "c".repeat(64), "image/jpeg", 10, 1600, 900, 1, null)
            )
        )
        val engine = PoetrySyncEngine(store, mockClient { req -> jsonResp(req, 200, "{}") }, NoOpAvatarStorage())

        engine.updateServerBaseUrl("https://b.example/poetry/")
        assertEquals("https://b.example/poetry", store.settings.serverBaseUrl)
        assertNull(store.settings.illustrationManifestEtag)
        assertTrue(store.illustrations.isEmpty())

        store.settings = store.settings.copy(illustrationManifestEtag = "etag-2")
        store.upsertIllustrations(
            listOf(
                PoemIllustrationEntity("DBJ-001", 0, 0, "江南可采莲，", "c".repeat(64), "image/jpeg", 10, 1600, 900, 1, null)
            )
        )
        engine.logoutCloud()
        assertNull(store.settings.illustrationManifestEtag)
        assertTrue(store.illustrations.isEmpty())
    }
}
