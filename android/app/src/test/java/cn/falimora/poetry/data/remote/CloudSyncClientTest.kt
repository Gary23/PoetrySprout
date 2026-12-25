package cn.falimora.poetry.data.remote

import cn.falimora.poetry.data.local.AppSettingsEntity
import cn.falimora.poetry.data.local.PoemEntity
import kotlinx.coroutines.async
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
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

private class InMemoryCloudAuthStore(
    initial: CloudAuthTokens = CloudAuthTokens(null, null, null)
) : CloudAuthStore {
    @Volatile
    private var tokens: CloudAuthTokens = initial

    @Synchronized
    override fun read(): CloudAuthTokens = tokens

    @Synchronized
    override fun saveLogin(accessToken: String, refreshToken: String, email: String) {
        tokens = CloudAuthTokens(
            accessToken = accessToken.takeUnless { it.isBlank() },
            refreshToken = refreshToken.takeUnless { it.isBlank() },
            email = email.takeUnless { it.isBlank() }
        )
    }

    @Synchronized
    override fun saveTokens(accessToken: String, refreshToken: String) {
        tokens = tokens.copy(
            accessToken = accessToken.takeUnless { it.isBlank() },
            refreshToken = refreshToken.takeUnless { it.isBlank() }
        )
    }

    @Synchronized
    override fun clear() {
        tokens = CloudAuthTokens(null, null, null)
    }
}

class CloudSyncClientTest {

    private val baseUrl = "https://mock.poetry.local/poetry"
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun mockHttpClient(handler: (Request, String) -> Response): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                val buf = Buffer()
                req.body?.writeTo(buf)
                handler(req, buf.readUtf8())
            })
            .build()

    private fun jsonResponse(request: Request, code: Int, json: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("HTTP $code")
            .body(json.toResponseBody(jsonType))
            .build()

    private fun samplePoem(): PoemEntity = PoemEntity(
        id = "poem_1",
        title = "静夜思",
        contentLines = listOf("床前明月光", "疑是地上霜"),
        pinyinLines = listOf(listOf("chuáng", "qián", "míng", "yuè", "guāng"))
    )

    @Test
    fun pushSync_refreshesExpiredAccessToken_andRotatesRefreshToken() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens(
                accessToken = "expired_access",
                refreshToken = "refresh_v1",
                email = "parent@example.com"
            )
        )
        val refreshCount = AtomicInteger(0)
        val pushAuthHeaders = mutableListOf<String?>()

        val httpClient = mockHttpClient { req, body ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> {
                    val auth = req.header("Authorization")
                    synchronized(pushAuthHeaders) { pushAuthHeaders.add(auth) }
                    if (auth == "Bearer fresh_access") {
                        jsonResponse(req, 200, """{"appliedPoemsCount":1,"appliedEventsCount":0}""")
                    } else {
                        jsonResponse(req, 401, """{"error":"UNAUTHORIZED","message":"登录状态已失效，请重新登录"}""")
                    }
                }
                "/poetry/api/v1/auth/refresh" -> {
                    refreshCount.incrementAndGet()
                    assertTrue(body.contains("refresh_v1"))
                    jsonResponse(req, 200, """{"accessToken":"fresh_access","refreshToken":"refresh_v2","expiresInSec":7200}""")
                }
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val result = client.pushSync(baseUrl, listOf(samplePoem()), emptyList())
        assertTrue(result.ok)
        assertEquals(1, result.pushedPoems)
        assertEquals(1, refreshCount.get())
        assertEquals(listOf("Bearer expired_access", "Bearer fresh_access"), pushAuthHeaders)
        assertEquals("fresh_access", store.read().accessToken)
        assertEquals("refresh_v2", store.read().refreshToken)
        assertEquals("parent@example.com", store.read().email)
    }

    @Test
    fun pullSync_refreshesExpiredAccessToken_andRetriesOnce() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens(
                accessToken = "expired_access",
                refreshToken = "refresh_v1",
                email = "parent@example.com"
            )
        )
        val pullAuthHeaders = mutableListOf<String?>()

        val httpClient = mockHttpClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/pull" -> {
                    val auth = req.header("Authorization")
                    synchronized(pullAuthHeaders) { pullAuthHeaders.add(auth) }
                    if (auth == "Bearer fresh_access") {
                        jsonResponse(
                            req,
                            200,
                            """{"serverTime":"2026-12-24T12:00:00.000Z","poems":[],"reviewLogs":[]}"""
                        )
                    } else {
                        jsonResponse(req, 401, """{"error":"UNAUTHORIZED"}""")
                    }
                }
                "/poetry/api/v1/auth/refresh" -> {
                    jsonResponse(req, 200, """{"accessToken":"fresh_access","refreshToken":"refresh_v2","expiresInSec":7200}""")
                }
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val result = client.pullSync(baseUrl, 0L)
        assertTrue(result.ok)
        assertEquals(listOf("Bearer expired_access", "Bearer fresh_access"), pullAuthHeaders)
        assertEquals("fresh_access", store.read().accessToken)
        assertEquals("refresh_v2", store.read().refreshToken)
    }

    @Test
    fun pushSync_clearsLocalAuth_whenRefreshTokenExpired() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens(
                accessToken = "expired_access",
                refreshToken = "expired_refresh",
                email = "parent@example.com"
            )
        )

        val httpClient = mockHttpClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> jsonResponse(req, 401, """{"error":"UNAUTHORIZED"}""")
                "/poetry/api/v1/auth/refresh" -> jsonResponse(req, 401, """{"error":"INVALID_REFRESH","message":"刷新凭证无效或已过期"}""")
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val result = client.pushSync(baseUrl, listOf(samplePoem()), emptyList())
        assertFalse(result.ok)
        assertTrue(result.message.contains("重新登录"))
        assertNull(client.getLoggedInEmail())
        assertFalse(client.isLoggedIn())
    }

    @Test
    fun pushSync_preservesLocalAuth_whenRefreshFailsWith502() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens(
                accessToken = "expired_access",
                refreshToken = "valid_refresh",
                email = "parent@example.com"
            )
        )

        val httpClient = mockHttpClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> jsonResponse(req, 401, """{"error":"UNAUTHORIZED"}""")
                "/poetry/api/v1/auth/refresh" -> jsonResponse(req, 502, """{"error":"BAD_GATEWAY"}""")
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val result = client.pushSync(baseUrl, listOf(samplePoem()), emptyList())
        assertFalse(result.ok)
        assertTrue(result.message.contains("502"))
        assertEquals("parent@example.com", client.getLoggedInEmail())
        assertTrue(client.isLoggedIn())
    }

    @Test
    fun concurrent401_refreshesTokenOnlyOnce_avoidingRotationCollision() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens(
                accessToken = "expired_access",
                refreshToken = "refresh_v1",
                email = "parent@example.com"
            )
        )
        val refreshCount = AtomicInteger(0)
        val initial401Latch = CountDownLatch(2)

        val httpClient = mockHttpClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push", "/poetry/api/v1/sync/pull" -> {
                    val auth = req.header("Authorization")
                    if (auth == "Bearer fresh_access") {
                        if (req.url.encodedPath.endsWith("/push")) {
                            jsonResponse(req, 200, """{"appliedPoemsCount":1,"appliedEventsCount":0}""")
                        } else {
                            jsonResponse(req, 200, """{"serverTime":"2026-12-24T12:00:00.000Z","poems":[],"reviewLogs":[]}""")
                        }
                    } else {
                        initial401Latch.countDown()
                        initial401Latch.await(2, TimeUnit.SECONDS)
                        jsonResponse(req, 401, """{"error":"UNAUTHORIZED"}""")
                    }
                }
                "/poetry/api/v1/auth/refresh" -> {
                    val n = refreshCount.incrementAndGet()
                    if (n == 1) {
                        jsonResponse(req, 200, """{"accessToken":"fresh_access","refreshToken":"refresh_v2","expiresInSec":7200}""")
                    } else {
                        jsonResponse(req, 401, """{"error":"INVALID_REFRESH"}""")
                    }
                }
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val pushDeferred = async { client.pushSync(baseUrl, listOf(samplePoem()), emptyList()) }
        val pullDeferred = async { client.pullSync(baseUrl, 0L) }
        val pushRes = pushDeferred.await()
        val pullRes = pullDeferred.await()

        assertTrue(pushRes.ok)
        assertTrue(pullRes.ok)
        assertEquals(1, refreshCount.get())
        assertEquals("fresh_access", store.read().accessToken)
        assertEquals("refresh_v2", store.read().refreshToken)
    }

    @Test
    fun pushSync_refreshesAutomatically_whenAccessTokenMissingButRefreshPresent() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens(
                accessToken = null,
                refreshToken = "refresh_v1",
                email = "parent@example.com"
            )
        )
        val httpClient = mockHttpClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/auth/refresh" -> {
                    jsonResponse(req, 200, """{"accessToken":"fresh_access","refreshToken":"refresh_v2","expiresInSec":7200}""")
                }
                "/poetry/api/v1/sync/push" -> {
                    assertEquals("Bearer fresh_access", req.header("Authorization"))
                    jsonResponse(req, 200, """{"appliedPoemsCount":0,"appliedEventsCount":0}""")
                }
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val result = client.pushSync(baseUrl, emptyList(), emptyList())
        assertTrue(result.ok)
        assertEquals("fresh_access", store.read().accessToken)
    }

    @Test
    fun pushSync_doesNotLoopInfinitely_whenRetryStillReturns401() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens(
                accessToken = "expired_access",
                refreshToken = "refresh_v1",
                email = "parent@example.com"
            )
        )
        val pushCount = AtomicInteger(0)
        val refreshCount = AtomicInteger(0)

        val httpClient = mockHttpClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> {
                    pushCount.incrementAndGet()
                    jsonResponse(req, 401, """{"error":"UNAUTHORIZED"}""")
                }
                "/poetry/api/v1/auth/refresh" -> {
                    refreshCount.incrementAndGet()
                    jsonResponse(req, 200, """{"accessToken":"fresh_access","refreshToken":"refresh_v2","expiresInSec":7200}""")
                }
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val result = client.pushSync(baseUrl, listOf(samplePoem()), emptyList())
        assertFalse(result.ok)
        assertTrue(result.message.contains("401"))
        assertEquals(2, pushCount.get())
        assertEquals(1, refreshCount.get())
        assertNull(client.getLoggedInEmail())
        assertFalse(client.isLoggedIn())
    }

    @Test
    fun pushSync_preservesLocalAuth_whenRefreshFailsWith403OrNetworkError() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens(
                accessToken = "expired_access",
                refreshToken = "valid_refresh",
                email = "parent@example.com"
            )
        )

        val forbiddenClient = mockHttpClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> jsonResponse(req, 401, """{"error":"UNAUTHORIZED"}""")
                "/poetry/api/v1/auth/refresh" -> jsonResponse(req, 403, """{"error":"FORBIDDEN"}""")
                else -> jsonResponse(req, 404, """{}""")
            }
        }
        val forbiddenRes = CloudSyncClient(store, forbiddenClient).pushSync(baseUrl, listOf(samplePoem()), emptyList())
        assertFalse(forbiddenRes.ok)
        assertTrue(forbiddenRes.message.contains("403"))
        assertEquals("parent@example.com", store.read().email)

        val ioErrorClient = mockHttpClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> jsonResponse(req, 401, """{"error":"UNAUTHORIZED"}""")
                "/poetry/api/v1/auth/refresh" -> throw IOException("timeout")
                else -> jsonResponse(req, 404, """{}""")
            }
        }
        val ioRes = CloudSyncClient(store, ioErrorClient).pushSync(baseUrl, listOf(samplePoem()), emptyList())
        assertFalse(ioRes.ok)
        assertTrue(ioRes.message.contains("刷新登录凭证失败"))
        assertEquals("parent@example.com", store.read().email)
        assertEquals("valid_refresh", store.read().refreshToken)
    }

    @Test
    fun concurrentMissingAccessToken_refreshesOnlyOnce() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens(
                accessToken = null,
                refreshToken = "refresh_v1",
                email = "parent@example.com"
            )
        )
        val refreshCount = AtomicInteger(0)
        val httpClient = mockHttpClient { req, _ ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/auth/refresh" -> {
                    Thread.sleep(50)
                    val n = refreshCount.incrementAndGet()
                    if (n == 1) {
                        jsonResponse(req, 200, """{"accessToken":"fresh_access","refreshToken":"refresh_v2","expiresInSec":7200}""")
                    } else {
                        jsonResponse(req, 401, """{"error":"INVALID_REFRESH"}""")
                    }
                }
                "/poetry/api/v1/sync/push" -> {
                    assertEquals("Bearer fresh_access", req.header("Authorization"))
                    jsonResponse(req, 200, """{"appliedPoemsCount":0,"appliedEventsCount":0}""")
                }
                "/poetry/api/v1/sync/pull" -> {
                    assertEquals("Bearer fresh_access", req.header("Authorization"))
                    jsonResponse(req, 200, """{"serverTime":"2026-12-24T12:00:00.000Z","poems":[],"reviewLogs":[]}""")
                }
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val pushDeferred = async { client.pushSync(baseUrl, emptyList(), emptyList()) }
        val pullDeferred = async { client.pullSync(baseUrl, 0L) }
        assertTrue(pushDeferred.await().ok)
        assertTrue(pullDeferred.await().ok)
        assertEquals(1, refreshCount.get())
    }

    @Test
    fun pushAndPull_parsesSettingsAndProfileRevisions() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens("acc", "ref", "parent@example.com")
        )
        var capturedBody = ""
        val httpClient = mockHttpClient { req, body ->
            when (req.url.encodedPath) {
                "/poetry/api/v1/sync/push" -> {
                    capturedBody = body
                    jsonResponse(
                        req,
                        200,
                        """
                        {
                          "appliedPoemsCount": 0,
                          "appliedEventsCount": 0,
                          "settingsResult": {"applied": true, "reason": "APPLIED", "revision": 3},
                          "profileResult": {"applied": true, "reason": "APPLIED", "revision": 2}
                        }
                        """.trimIndent()
                    )
                }
                "/poetry/api/v1/sync/pull" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "serverTime": "2026-12-25T10:00:00.000Z",
                      "settings": {"dailyReviewCap": 10, "targetRetention": 0.9, "revision": 3},
                      "profile": {"nickname": "小哪吒", "profileRevision": 2, "avatarSha256": "abc123", "avatarRevision": 4, "totalStars": 8, "streakDays": 2},
                      "poems": [],
                      "reviewLogs": []
                    }
                    """.trimIndent()
                )
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val localSettings = AppSettingsEntity(
            childNickname = "小哪吒",
            dailyReviewCap = 10,
            targetRetention = 0.90,
            settingsDirty = true,
            settingsUpdatedAtMs = 1_766_656_800_000L,
            settingsBaseRevision = 2,
            profileDirty = true,
            profileUpdatedAtMs = 1_766_656_800_000L,
            profileBaseRevision = 1
        )
        val pushRes = client.pushSync(baseUrl, emptyList(), emptyList(), settings = localSettings, pushSettings = true, pushProfile = true)
        assertTrue(pushRes.ok)
        assertTrue(capturedBody.contains("\"settings\""))
        assertTrue(capturedBody.contains("\"profile\""))
        assertEquals(3, pushRes.settingsResult?.revision)
        assertEquals(2, pushRes.profileResult?.revision)

        val pullRes = client.pullSync(baseUrl, 0L)
        assertTrue(pullRes.ok)
        assertEquals(3, pullRes.settings?.revision)
        assertEquals(10, pullRes.settings?.dailyReviewCap)
        assertEquals("小哪吒", pullRes.profile?.nickname)
        assertEquals("abc123", pullRes.profile?.avatarSha256)
        assertEquals(4, pullRes.profile?.avatarRevision)
    }

    @Test
    fun avatarEndpoints_handleConflict304And404WithTokenRefresh() = runBlocking {
        val store = InMemoryCloudAuthStore(
            CloudAuthTokens("expired_acc", "ref_v1", "parent@example.com")
        )
        val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
        var getStep = 0
        val httpClient = mockHttpClient { req, _ ->
            when {
                req.url.encodedPath == "/poetry/api/v1/auth/refresh" ->
                    jsonResponse(req, 200, """{"accessToken":"fresh_acc","refreshToken":"ref_v2"}""")
                req.url.encodedPath == "/poetry/api/v1/profile/avatar" && req.method == "PUT" -> {
                    if (req.header("Authorization") != "Bearer fresh_acc") {
                        jsonResponse(req, 401, """{"error":"UNAUTHORIZED"}""")
                    } else {
                        assertEquals("1", req.header("X-Base-Revision"))
                        jsonResponse(
                            req,
                            200,
                            """{"ok":true,"applied":false,"reason":"CONFLICT_SERVER_NEWER","avatarSha256":"server_sha","avatarRevision":5}"""
                        )
                    }
                }
                req.url.encodedPath == "/poetry/api/v1/profile/avatar" && req.method == "GET" -> {
                    getStep++
                    when (getStep) {
                        1 -> Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("ETag", "\"server_sha\"")
                            .body(fakeJpeg.toResponseBody("image/jpeg".toMediaType()))
                            .build()
                        2 -> Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(304)
                            .message("Not Modified")
                            .body(ByteArray(0).toResponseBody(null))
                            .build()
                        else -> jsonResponse(req, 404, """{"error":"AVATAR_NOT_FOUND"}""")
                    }
                }
                req.url.encodedPath == "/poetry/api/v1/profile/avatar" && req.method == "DELETE" ->
                    jsonResponse(req, 200, """{"ok":true,"applied":true,"reason":"APPLIED","avatarSha256":null,"avatarRevision":6}""")
                else -> jsonResponse(req, 404, """{}""")
            }
        }

        val client = CloudSyncClient(store, httpClient)
        val putRes = client.uploadAvatar(baseUrl, fakeJpeg, baseRevision = 1, updatedAtMs = 1_766_656_800_000L)
        assertTrue(putRes.ok)
        assertFalse(putRes.applied)
        assertEquals("CONFLICT_SERVER_NEWER", putRes.reason)
        assertEquals("server_sha", putRes.avatarSha256)
        assertEquals(5, putRes.avatarRevision)

        val dl1 = client.downloadAvatar(baseUrl, ifNoneMatchSha256 = null)
        assertTrue(dl1 is AvatarDownloadResult.Downloaded)
        assertEquals("server_sha", (dl1 as AvatarDownloadResult.Downloaded).sha256)

        val dl2 = client.downloadAvatar(baseUrl, ifNoneMatchSha256 = "server_sha")
        assertTrue(dl2 is AvatarDownloadResult.NotModified)

        val dl3 = client.downloadAvatar(baseUrl, ifNoneMatchSha256 = null)
        assertTrue(dl3 is AvatarDownloadResult.NotFound)

        val delRes = client.deleteAvatar(baseUrl, baseRevision = 5, updatedAtMs = 1_766_656_900_000L)
        assertTrue(delRes.ok)
        assertTrue(delRes.applied)
        assertNull(delRes.avatarSha256)
        assertEquals(6, delRes.avatarRevision)
    }
}
