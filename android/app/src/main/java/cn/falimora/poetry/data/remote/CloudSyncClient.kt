package cn.falimora.poetry.data.remote

import android.content.Context
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.ReviewLogEntity
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.util.concurrent.TimeUnit

data class AuthResult(
    val ok: Boolean,
    val message: String,
    val email: String? = null
)

data class SyncResult(
    val ok: Boolean,
    val message: String,
    val pushedPoems: Int = 0,
    val pushedEvents: Int = 0,
    val pulledPoems: Int = 0,
    val pulledLogs: Int = 0
)

data class PulledSettings(
    val dailyReviewCap: Int?,
    val dayCutoffHour: Int?,
    val targetRetention: Double?,
    val maxIntervalDays: Int?,
    val showPinyinByDefault: Boolean?,
    val parentLockEnabled: Boolean?,
    val ttsSpeed: Float?
)

data class PullSyncResult(
    val ok: Boolean,
    val message: String,
    val serverTimeMs: Long? = null,
    val totalStars: Int? = null,
    val streakDays: Int? = null,
    val lastActiveOn: String? = null,
    val settings: PulledSettings? = null,
    val poems: List<PoemEntity> = emptyList(),
    val reviewLogs: List<ReviewLogEntity> = emptyList()
)

internal data class CloudAuthTokens(
    val accessToken: String?,
    val refreshToken: String?,
    val email: String?
)

internal interface CloudAuthStore {
    fun read(): CloudAuthTokens
    fun saveLogin(accessToken: String, refreshToken: String, email: String)
    fun saveTokens(accessToken: String, refreshToken: String)
    fun clear()
}

private class SharedPreferencesCloudAuthStore(context: Context) : CloudAuthStore {
    private val prefs = context.applicationContext.getSharedPreferences("poetry_cloud_auth", Context.MODE_PRIVATE)

    override fun read(): CloudAuthTokens = CloudAuthTokens(
        accessToken = prefs.getString("accessToken", null)?.takeUnless { it.isBlank() },
        refreshToken = prefs.getString("refreshToken", null)?.takeUnless { it.isBlank() },
        email = prefs.getString("email", null)?.takeUnless { it.isBlank() }
    )

    override fun saveLogin(accessToken: String, refreshToken: String, email: String) {
        prefs.edit()
            .putString("accessToken", accessToken)
            .putString("refreshToken", refreshToken)
            .putString("email", email)
            .apply()
    }

    override fun saveTokens(accessToken: String, refreshToken: String) {
        prefs.edit()
            .putString("accessToken", accessToken)
            .putString("refreshToken", refreshToken)
            .apply()
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }
}

/**
 * 阿里云私有后端同步客户端（对接 Caddy + Fastify 5 + JWT/RefreshToken）
 */
class CloudSyncClient internal constructor(
    private val authStore: CloudAuthStore,
    private val client: OkHttpClient = defaultHttpClient()
) {
    constructor(context: Context) : this(
        authStore = SharedPreferencesCloudAuthStore(context),
        client = defaultHttpClient()
    )

    private val gson = Gson()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val refreshLock = Any()

    private sealed class AuthorizedResponse {
        data class Http(val code: Int, val body: String) : AuthorizedResponse()
        data class Failure(val message: String) : AuthorizedResponse()
    }

    private sealed class RefreshResult {
        data class Success(val accessToken: String) : RefreshResult()
        data class Failure(val message: String) : RefreshResult()
    }

    fun getLoggedInEmail(): String? = authStore.read().email
    fun isLoggedIn(): Boolean {
        val tokens = authStore.read()
        return !tokens.accessToken.isNullOrBlank() || !tokens.refreshToken.isNullOrBlank()
    }

    fun logout() {
        authStore.clear()
    }

    suspend fun loginOrRegister(
        baseUrl: String,
        email: String,
        password: String,
        register: Boolean,
        childNickname: String = "乐乐"
    ): AuthResult = withContext(Dispatchers.IO) {
        try {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val path = if (register) "/api/v1/auth/register" else "/api/v1/auth/login"
            val payload = mutableMapOf<String, Any>("email" to email.trim(), "password" to password)
            if (register) payload["childNickname"] = childNickname

            val req = Request.Builder()
                .url("$cleanBase$path")
                .post(gson.toJson(payload).toRequestBody(jsonType))
                .build()

            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                val obj = runCatching { gson.fromJson(bodyStr, JsonObject::class.java) }.getOrNull()
                if (!resp.isSuccessful || obj == null) {
                    val msg = obj?.optStringOrNull("message") ?: "服务器返回 ${resp.code}"
                    return@withContext AuthResult(false, msg)
                }
                val access = obj.optStringOrNull("accessToken").orEmpty()
                val refresh = obj.optStringOrNull("refreshToken").orEmpty()
                if (access.isBlank()) {
                    return@withContext AuthResult(false, "登录失败：服务端未返回有效访问凭证")
                }
                authStore.saveLogin(access, refresh, email.trim())
                AuthResult(true, if (register) "注册并登录成功" else "登录成功", email.trim())
            }
        } catch (e: Exception) {
            AuthResult(false, "连接云端失败：${e.localizedMessage ?: "请检查网络或域名"}")
        }
    }

    suspend fun pushSync(
        baseUrl: String,
        poems: List<PoemEntity>,
        unsyncedLogs: List<ReviewLogEntity>
    ): SyncResult = withContext(Dispatchers.IO) {
        try {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val poemDtos = poems.map { p ->
                mapOf(
                    "id" to p.id,
                    "presetCode" to p.presetCode,
                    "title" to p.title,
                    "dynasty" to p.dynasty,
                    "author" to p.author,
                    "contentLines" to p.contentLines,
                    "pinyinLines" to p.pinyinLines,
                    "translation" to p.translation,
                    "tags" to p.tags,
                    "weakLineIndices" to p.weakLineIndices,
                    "status" to p.status,
                    "pausedPrevStatus" to p.pausedPrevStatus,
                    "subPhase" to p.subPhase,
                    "difficulty" to p.difficulty,
                    "stability" to p.stability,
                    "recoveryTargetS" to p.recoveryTargetS,
                    "startedAt" to Instant.ofEpochMilli(p.startedAtMs).toString(),
                    "firstRecitedAt" to p.firstRecitedAtMs?.let { Instant.ofEpochMilli(it).toString() },
                    "lastReviewedAt" to p.lastReviewedAtMs?.let { Instant.ofEpochMilli(it).toString() },
                    "nextDueAt" to p.nextDueAtMs?.let { Instant.ofEpochMilli(it).toString() },
                    "graduatedAt" to p.graduatedAtMs?.let { Instant.ofEpochMilli(it).toString() },
                    "learningReadDays" to p.learningReadDays,
                    "learningReadCount" to p.learningReadCount,
                    "learningPeekCount" to p.learningPeekCount,
                    "lastReadAt" to p.lastReadAtMs?.let { Instant.ofEpochMilli(it).toString() },
                    "lapseStreak" to p.lapseStreak,
                    "totalLapses" to p.totalLapses,
                    "isLeech" to p.isLeech,
                    "version" to p.version,
                    "deletedAt" to p.deletedAtMs?.let { Instant.ofEpochMilli(it).toString() }
                )
            }
            val eventDtos = unsyncedLogs.map { l ->
                val cfgObj = l.cfgSnapshotJson?.let {
                    runCatching { JsonParser.parseString(it).asJsonObject }.getOrNull()
                }
                mapOf(
                    "clientEventId" to l.clientEventId,
                    "poemId" to l.poemId,
                    "rating" to l.rating,
                    "reviewedAt" to Instant.ofEpochMilli(l.reviewedAtMs).toString(),
                    "assistMode" to (l.assistMode ?: "BLIND"),
                    "peekCount" to l.peekCount,
                    "weakLineIndices" to l.weakLineIndices,
                    "cfgSnapshot" to cfgObj
                )
            }

            val payloadJson = gson.toJson(
                mapOf(
                    "schemaVersion" to 2,
                    "poems" to poemDtos,
                    "reviewEvents" to eventDtos
                )
            )

            val resp = executeAuthorizedRequest(
                cleanBase = cleanBase,
                notLoggedInMessage = "尚未登录阿里云账号（离线本地模式正常运行）",
                actionLabel = "推送"
            ) { token ->
                Request.Builder()
                    .url("$cleanBase/api/v1/sync/push")
                    .header("Authorization", "Bearer $token")
                    .post(payloadJson.toRequestBody(jsonType))
                    .build()
            }

            when (resp) {
                is AuthorizedResponse.Failure -> SyncResult(false, resp.message)
                is AuthorizedResponse.Http -> {
                    when {
                        resp.code == 409 -> SyncResult(false, "服务端要求升级客户端同步协议 (409)")
                        resp.code == 401 -> {
                            authStore.clear()
                            SyncResult(false, "推送失败：登录校验未通过 (HTTP 401)，请重新登录")
                        }
                        resp.code !in 200..299 -> SyncResult(false, "推送失败 (HTTP ${resp.code})")
                        else -> {
                            val obj = runCatching { gson.fromJson(resp.body, JsonObject::class.java) }.getOrNull()
                            val pCnt = obj?.optIntOrNull("appliedPoemsCount") ?: 0
                            val eCnt = obj?.optIntOrNull("appliedEventsCount") ?: 0
                            SyncResult(true, "推送成功", pushedPoems = pCnt, pushedEvents = eCnt)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            SyncResult(false, "同步异常：${e.localizedMessage ?: "网络不可达"}")
        }
    }

    suspend fun pullSync(baseUrl: String, sinceMs: Long?): PullSyncResult = withContext(Dispatchers.IO) {
        try {
            val cleanBase = baseUrl.trim().trimEnd('/')
            val sinceIso = Instant.ofEpochMilli(sinceMs ?: 0L).toString()

            val resp = executeAuthorizedRequest(
                cleanBase = cleanBase,
                notLoggedInMessage = "未登录云端账号",
                actionLabel = "拉取"
            ) { token ->
                Request.Builder()
                    .url("$cleanBase/api/v1/sync/pull?since=$sinceIso")
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build()
            }

            when (resp) {
                is AuthorizedResponse.Failure -> PullSyncResult(false, resp.message)
                is AuthorizedResponse.Http -> {
                    if (resp.code == 401) {
                        authStore.clear()
                        return@withContext PullSyncResult(false, "拉取失败：登录校验未通过 (HTTP 401)，请重新登录")
                    }
                    if (resp.code !in 200..299) {
                        return@withContext PullSyncResult(false, "拉取失败 (HTTP ${resp.code})")
                    }
                    val root = JsonParser.parseString(resp.body).asJsonObject
                    val serverTimeMs = root.optIsoMs("serverTime") ?: System.currentTimeMillis()
                    val profileObj = root.getAsJsonObjectOrNull("profile")
                    val settingsObj = root.getAsJsonObjectOrNull("settings")

                    val pulledSettings = settingsObj?.let { s ->
                        PulledSettings(
                            dailyReviewCap = s.optIntOrNull("dailyReviewCap"),
                            dayCutoffHour = s.optIntOrNull("dayCutoffHour"),
                            targetRetention = s.optDoubleOrNull("targetRetention"),
                            maxIntervalDays = s.optIntOrNull("maxIntervalDays"),
                            showPinyinByDefault = s.optBoolOrNull("showPinyinByDefault"),
                            parentLockEnabled = s.optBoolOrNull("parentLockEnabled"),
                            ttsSpeed = s.optDoubleOrNull("ttsSpeed")?.toFloat()
                        )
                    }

                    val strListType = object : TypeToken<List<String>>() {}.type
                    val nestedStrType = object : TypeToken<List<List<String>>>() {}.type
                    val intListType = object : TypeToken<List<Int>>() {}.type

                    val poems = mutableListOf<PoemEntity>()
                    root.getAsJsonArray("poems")?.forEach { el ->
                        val o = el.asJsonObject
                        poems.add(
                            PoemEntity(
                                id = o.get("id").asString,
                                presetCode = o.optStringOrNull("presetCode"),
                                title = o.get("title").asString,
                                dynasty = o.optStringOrNull("dynasty"),
                                author = o.optStringOrNull("author"),
                                contentLines = gson.fromJson(o.get("contentLines"), strListType) ?: emptyList(),
                                pinyinLines = gson.fromJson(o.get("pinyinLines"), nestedStrType) ?: emptyList(),
                                translation = o.optStringOrNull("translation"),
                                tags = gson.fromJson(o.get("tags"), strListType) ?: emptyList(),
                                weakLineIndices = gson.fromJson(o.get("weakLineIndices"), intListType) ?: emptyList(),
                                status = o.optStringOrNull("status") ?: "LEARNING",
                                pausedPrevStatus = o.optStringOrNull("pausedPrevStatus"),
                                subPhase = o.optStringOrNull("subPhase") ?: "NONE",
                                difficulty = o.optDoubleOrNull("difficulty") ?: 5.0,
                                stability = o.optDoubleOrNull("stability") ?: 0.0,
                                recoveryTargetS = o.optDoubleOrNull("recoveryTargetS"),
                                startedAtMs = o.optIsoMs("startedAt") ?: System.currentTimeMillis(),
                                firstRecitedAtMs = o.optIsoMs("firstRecitedAt"),
                                lastReviewedAtMs = o.optIsoMs("lastReviewedAt"),
                                nextDueAtMs = o.optIsoMs("nextDueAt"),
                                graduatedAtMs = o.optIsoMs("graduatedAt"),
                                learningReadDays = o.optIntOrNull("learningReadDays") ?: 0,
                                learningReadCount = o.optIntOrNull("learningReadCount") ?: 0,
                                learningPeekCount = o.optIntOrNull("learningPeekCount") ?: 0,
                                lastReadAtMs = o.optIsoMs("lastReadAt"),
                                lapseStreak = o.optIntOrNull("lapseStreak") ?: 0,
                                totalLapses = o.optIntOrNull("totalLapses") ?: 0,
                                isLeech = o.optBoolOrNull("isLeech") ?: false,
                                version = o.optIntOrNull("version") ?: 1,
                                deletedAtMs = o.optIsoMs("deletedAt"),
                                updatedAtMs = o.optIsoMs("updatedAt") ?: System.currentTimeMillis()
                            )
                        )
                    }

                    val reviewLogs = mutableListOf<ReviewLogEntity>()
                    root.getAsJsonArray("reviewLogs")?.forEach { el ->
                        val o = el.asJsonObject
                        reviewLogs.add(
                            ReviewLogEntity(
                                id = o.get("id").asString,
                                clientEventId = o.get("clientEventId").asString,
                                poemId = o.get("poemId").asString,
                                rating = o.get("rating").asString,
                                reviewedAtMs = o.optIsoMs("reviewedAt") ?: System.currentTimeMillis(),
                                assistMode = o.optStringOrNull("assistMode"),
                                peekCount = o.optIntOrNull("peekCount") ?: 0,
                                effectiveRating = o.optStringOrNull("effectiveRating"),
                                cfgSnapshotJson = o.get("cfgSnapshot")?.takeIf { !it.isJsonNull }?.toString(),
                                starsAwarded = o.optIntOrNull("starsAwarded") ?: 0,
                                weakLineIndices = gson.fromJson(o.get("weakLineIndices"), intListType) ?: emptyList(),
                                beforeSnapshotJson = o.get("beforeSnapshot")?.toString() ?: "{}",
                                afterSnapshotJson = o.get("afterSnapshot")?.toString() ?: "{}",
                                revertedAtMs = o.optIsoMs("revertedAt"),
                                synced = true
                            )
                        )
                    }

                    PullSyncResult(
                        ok = true,
                        message = "拉取成功",
                        serverTimeMs = serverTimeMs,
                        totalStars = profileObj?.optIntOrNull("totalStars"),
                        streakDays = profileObj?.optIntOrNull("streakDays"),
                        lastActiveOn = profileObj?.optStringOrNull("lastActiveOn"),
                        settings = pulledSettings,
                        poems = poems,
                        reviewLogs = reviewLogs
                    )
                }
            }
        } catch (e: Exception) {
            PullSyncResult(false, "拉取异常：${e.localizedMessage ?: "网络不可达"}")
        }
    }

    private fun executeAuthorizedRequest(
        cleanBase: String,
        notLoggedInMessage: String,
        actionLabel: String,
        buildRequest: (String) -> Request
    ): AuthorizedResponse {
        val initialTokens = authStore.read()
        val initialAccess = initialTokens.accessToken
        val token = if (!initialAccess.isNullOrBlank()) {
            initialAccess
        } else if (!initialTokens.refreshToken.isNullOrBlank()) {
            when (val refreshed = refreshAccessToken(cleanBase, expectedUsedToken = null, actionLabel = actionLabel)) {
                is RefreshResult.Success -> refreshed.accessToken
                is RefreshResult.Failure -> return AuthorizedResponse.Failure(refreshed.message)
            }
        } else {
            return AuthorizedResponse.Failure(notLoggedInMessage)
        }

        val firstResp = client.newCall(buildRequest(token)).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty()
        }
        if (firstResp.first != 401) {
            return AuthorizedResponse.Http(firstResp.first, firstResp.second)
        }

        val nextToken = when (val refreshed = refreshAccessToken(cleanBase, expectedUsedToken = token, actionLabel = actionLabel)) {
            is RefreshResult.Success -> refreshed.accessToken
            is RefreshResult.Failure -> return AuthorizedResponse.Failure(refreshed.message)
        }

        val retryResp = client.newCall(buildRequest(nextToken)).execute().use { resp ->
            resp.code to resp.body?.string().orEmpty()
        }
        return AuthorizedResponse.Http(retryResp.first, retryResp.second)
    }

    private fun refreshAccessToken(
        cleanBase: String,
        expectedUsedToken: String?,
        actionLabel: String
    ): RefreshResult = synchronized(refreshLock) {
        val latest = authStore.read()
        // 并发请求中若已有其他线程完成刷新，直接复用新凭证，避免旧 refreshToken 轮换碰撞
        if (!latest.accessToken.isNullOrBlank() &&
            (expectedUsedToken == null || latest.accessToken != expectedUsedToken)
        ) {
            return@synchronized RefreshResult.Success(latest.accessToken)
        }

        val refreshToken = latest.refreshToken
        if (refreshToken.isNullOrBlank()) {
            authStore.clear()
            return@synchronized RefreshResult.Failure("云端登录状态已失效，请重新登录（本地数据已保留）")
        }

        val req = Request.Builder()
            .url("$cleanBase/api/v1/auth/refresh")
            .post(gson.toJson(mapOf("refreshToken" to refreshToken)).toRequestBody(jsonType))
            .build()

        return@synchronized try {
            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                val obj = runCatching { gson.fromJson(bodyStr, JsonObject::class.java) }.getOrNull()
                val errorCode = obj?.optStringOrNull("error")
                when {
                    resp.code == 401 || errorCode == "INVALID_REFRESH" -> {
                        authStore.clear()
                        val serverMsg = obj?.optStringOrNull("message")
                        val msg = if (!serverMsg.isNullOrBlank()) {
                            "云端登录已过期（$serverMsg），请重新登录"
                        } else {
                            "云端登录已过期，请重新登录"
                        }
                        RefreshResult.Failure(msg)
                    }
                    !resp.isSuccessful || obj == null -> {
                        RefreshResult.Failure("${actionLabel}失败：凭证刷新服务异常 (HTTP ${resp.code})")
                    }
                    else -> {
                        val newAccess = obj.optStringOrNull("accessToken").orEmpty()
                        val newRefresh = obj.optStringOrNull("refreshToken").orEmpty().ifBlank { refreshToken }
                        if (newAccess.isBlank()) {
                            RefreshResult.Failure("${actionLabel}失败：服务端未返回有效访问凭证")
                        } else {
                            authStore.saveTokens(newAccess, newRefresh)
                            RefreshResult.Success(newAccess)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            RefreshResult.Failure("${actionLabel}异常：刷新登录凭证失败（${e.localizedMessage ?: "网络不可达"}）")
        }
    }

    private fun JsonObject.getAsJsonObjectOrNull(key: String): JsonObject? {
        val el: JsonElement = get(key) ?: return null
        return if (el.isJsonNull || !el.isJsonObject) null else el.asJsonObject
    }

    private fun JsonObject.optStringOrNull(key: String): String? {
        val el = get(key) ?: return null
        return if (el.isJsonNull) null else el.asString
    }

    private fun JsonObject.optIntOrNull(key: String): Int? {
        val el = get(key) ?: return null
        return if (el.isJsonNull) null else el.asInt
    }

    private fun JsonObject.optDoubleOrNull(key: String): Double? {
        val el = get(key) ?: return null
        return if (el.isJsonNull) null else el.asDouble
    }

    private fun JsonObject.optBoolOrNull(key: String): Boolean? {
        val el = get(key) ?: return null
        return if (el.isJsonNull) null else el.asBoolean
    }

    private fun JsonObject.optIsoMs(key: String): Long? {
        val str = optStringOrNull(key) ?: return null
        return runCatching { Instant.parse(str).toEpochMilli() }.getOrNull()
    }

    companion object {
        private fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .build()
    }
}
