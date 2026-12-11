package cn.falimora.poetry.data.remote

import android.content.Context
import cn.falimora.poetry.data.local.PoemEntity
import cn.falimora.poetry.data.local.ReviewLogEntity
import com.google.gson.Gson
import com.google.gson.JsonObject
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
    val pushedEvents: Int = 0
)

/**
 * 阿里云私有后端同步客户端（对接 Caddy + Fastify 5 + JWT/RefreshToken）
 */
class CloudSyncClient(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("poetry_cloud_auth", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    fun getLoggedInEmail(): String? = prefs.getString("email", null)
    fun isLoggedIn(): Boolean = !prefs.getString("accessToken", null).isNullOrBlank()

    fun logout() {
        prefs.edit().clear().apply()
    }

    suspend fun loginOrRegister(
        baseUrl: String,
        email: String,
        password: String,
        register: Boolean,
        childNickname: String = "乐乐"
    ): AuthResult = withContext(Dispatchers.IO) {
        try {
            val cleanBase = baseUrl.trimEnd('/')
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
                    val msg = obj?.get("message")?.asString ?: "服务器返回 ${resp.code}"
                    return@withContext AuthResult(false, msg)
                }
                val access = obj.get("accessToken")?.asString.orEmpty()
                val refresh = obj.get("refreshToken")?.asString.orEmpty()
                prefs.edit()
                    .putString("accessToken", access)
                    .putString("refreshToken", refresh)
                    .putString("email", email.trim())
                    .apply()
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
        val token = prefs.getString("accessToken", null)
            ?: return@withContext SyncResult(false, "尚未登录阿里云账号（离线本地模式正常运行）")
        try {
            val cleanBase = baseUrl.trimEnd('/')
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
                    "stage" to p.stage,
                    "easeFactor" to p.easeFactor,
                    "startedAt" to Instant.ofEpochMilli(p.startedAtMs).toString(),
                    "firstRecitedAt" to p.firstRecitedAtMs?.let { Instant.ofEpochMilli(it).toString() },
                    "lastReviewedAt" to p.lastReviewedAtMs?.let { Instant.ofEpochMilli(it).toString() },
                    "nextDueAt" to p.nextDueAtMs?.let { Instant.ofEpochMilli(it).toString() },
                    "relearnSteps" to p.relearnSteps,
                    "relearnStepIndex" to p.relearnStepIndex,
                    "relearnFuzzyStreak" to p.relearnFuzzyStreak,
                    "resumeStage" to p.resumeStage,
                    "masteredCheckCount" to p.masteredCheckCount,
                    "lapseStreak" to p.lapseStreak,
                    "totalLapses" to p.totalLapses,
                    "isLeech" to p.isLeech,
                    "version" to p.version
                )
            }
            val eventDtos = unsyncedLogs.map { l ->
                mapOf(
                    "clientEventId" to l.clientEventId,
                    "poemId" to l.poemId,
                    "rating" to l.rating,
                    "reviewedAt" to Instant.ofEpochMilli(l.reviewedAtMs).toString(),
                    "assistMode" to l.assistMode,
                    "weakLineIndices" to l.weakLineIndices
                )
            }

            val req = Request.Builder()
                .url("$cleanBase/api/v1/sync/push")
                .header("Authorization", "Bearer $token")
                .post(gson.toJson(mapOf("poems" to poemDtos, "reviewEvents" to eventDtos)).toRequestBody(jsonType))
                .build()

            client.newCall(req).execute().use { resp ->
                val bodyStr = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext SyncResult(false, "同步失败 (HTTP ${resp.code})")
                }
                val obj = gson.fromJson(bodyStr, JsonObject::class.java)
                val pCnt = obj?.get("appliedPoemsCount")?.asInt ?: 0
                val eCnt = obj?.get("appliedEventsCount")?.asInt ?: 0
                SyncResult(true, "已同步至阿里云（诗 $pCnt 首 / 打卡 $eCnt 条）", pCnt, eCnt)
            }
        } catch (e: Exception) {
            SyncResult(false, "离线模式：${e.localizedMessage ?: "无法连接服务器"}")
        }
    }
}
