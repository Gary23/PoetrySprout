package cn.falimora.poetry.data.local

import android.content.Context
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

data class SavedIllustration(
    val relativePath: String,
    val sha256: String
)

interface IllustrationStorage {
    suspend fun saveRemoteBytes(
        presetCode: String,
        sceneIndex: Int,
        bytes: ByteArray,
        expectedSha256: String,
        mimeType: String
    ): SavedIllustration?

    fun resolveFile(relativePath: String?): File?
    fun touchFile(relativePath: String?)
    fun markInFlight(relativePath: String)
    fun unmarkInFlight(relativePath: String)
    fun expectedRelativePath(presetCode: String, sceneIndex: Int, sha256: String, mimeType: String): String?
    fun cleanupUnusedFiles(validRelativePaths: Set<String>, protectedRelativePaths: Set<String> = emptySet())
    fun trimToQuota(
        maxBytes: Long = MAX_CACHE_BYTES,
        targetBytes: Long = TARGET_CACHE_BYTES,
        protectedRelativePaths: Set<String> = emptySet()
    ): List<String>

    companion object {
        const val MAX_CACHE_BYTES = 150L * 1024L * 1024L
        const val TARGET_CACHE_BYTES = 120L * 1024L * 1024L
    }
}

/**
 * 基于文件系统私有目录的古诗绘本离线存储：
 * - 按 sha256 原子落盘并校验证书完整性与可解码性；
 * - 维护在途写入路径集合与 60s 近期写入宽限期，彻底避免并发清理误删。
 */
internal class FileIllustrationStorage(
    private val baseFilesDir: File,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val isValidImageBytes: (ByteArray) -> Boolean = ::defaultBitmapBoundsCheck
) : IllustrationStorage {

    private val illustrationDir = File(baseFilesDir, DIR_NAME)
    private val inFlightPaths = ConcurrentHashMap.newKeySet<String>()

    override fun expectedRelativePath(
        presetCode: String,
        sceneIndex: Int,
        sha256: String,
        mimeType: String
    ): String? {
        val safeCode = presetCode.trim()
        if (!SAFE_CODE_RE.matches(safeCode) || sceneIndex < 0) return null
        val normalizedSha = sha256.trim().lowercase()
        if (!SHA256_RE.matches(normalizedSha)) return null
        val ext = mimeToExtension(mimeType) ?: return null
        return "$DIR_NAME/${safeCode}_${sceneIndex}_${normalizedSha.take(12)}.$ext"
    }

    override fun markInFlight(relativePath: String) {
        inFlightPaths.add(relativePath)
    }

    override fun unmarkInFlight(relativePath: String) {
        inFlightPaths.remove(relativePath)
    }

    override suspend fun saveRemoteBytes(
        presetCode: String,
        sceneIndex: Int,
        bytes: ByteArray,
        expectedSha256: String,
        mimeType: String
    ): SavedIllustration? = withContext(Dispatchers.IO) {
        if (bytes.isEmpty() || bytes.size > MAX_ILLUSTRATION_BYTES) return@withContext null
        val relPath = expectedRelativePath(presetCode, sceneIndex, expectedSha256, mimeType)
            ?: return@withContext null
        val actualSha = sha256Hex(bytes)
        if (!actualSha.equals(expectedSha256, ignoreCase = true)) {
            return@withContext null
        }
        if (!isValidImageBytes(bytes)) {
            return@withContext null
        }

        inFlightPaths.add(relPath)
        try {
            writeAtomically(relPath, bytes)
            SavedIllustration(relativePath = relPath, sha256 = actualSha)
        } catch (_: Throwable) {
            inFlightPaths.remove(relPath)
            null
        }
    }

    override fun resolveFile(relativePath: String?): File? {
        if (relativePath.isNullOrBlank()) return null
        return runCatching {
            val root = illustrationDir.canonicalFile
            val candidate = File(baseFilesDir, relativePath).canonicalFile
            if (!candidate.path.startsWith(root.path + File.separator)) return null
            candidate.takeIf { it.isFile && it.length() > 0L }
        }.getOrNull()
    }

    override fun touchFile(relativePath: String?) {
        val file = resolveFile(relativePath) ?: return
        runCatching { file.setLastModified(clockMs()) }
    }

    override fun cleanupUnusedFiles(
        validRelativePaths: Set<String>,
        protectedRelativePaths: Set<String>
    ) {
        if (!illustrationDir.exists()) return
        val rootPath = runCatching { baseFilesDir.canonicalPath }.getOrNull() ?: return
        val now = clockMs()
        val keepSet = HashSet<String>(validRelativePaths.size + protectedRelativePaths.size + inFlightPaths.size)
        validRelativePaths.forEach { keep ->
            runCatching { File(baseFilesDir, keep).canonicalPath }.getOrNull()?.let { keepSet.add(it) }
        }
        protectedRelativePaths.forEach { keep ->
            runCatching { File(baseFilesDir, keep).canonicalPath }.getOrNull()?.let { keepSet.add(it) }
        }
        inFlightPaths.forEach { keep ->
            runCatching { File(baseFilesDir, keep).canonicalPath }.getOrNull()?.let { keepSet.add(it) }
        }

        illustrationDir.listFiles()?.forEach { f ->
            if (!f.isFile) return@forEach
            val canon = runCatching { f.canonicalPath }.getOrNull() ?: return@forEach
            if (!canon.startsWith(rootPath + File.separator)) return@forEach
            if (canon in keepSet) return@forEach
            // 60s 写入宽限期，防止刚写盘尚未回写 DB 的在途文件被误删
            val ageMs = now - f.lastModified()
            if (ageMs in 0 until RECENT_WRITE_GRACE_MS) return@forEach
            runCatching { f.delete() }
        }
    }

    override fun trimToQuota(
        maxBytes: Long,
        targetBytes: Long,
        protectedRelativePaths: Set<String>
    ): List<String> {
        if (!illustrationDir.exists()) return emptyList()
        val files = illustrationDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") } ?: return emptyList()
        var totalBytes = files.sumOf { it.length() }
        if (totalBytes <= maxBytes) return emptyList()

        val protectedCanon = HashSet<String>(protectedRelativePaths.size + inFlightPaths.size)
        protectedRelativePaths.forEach { rel ->
            runCatching { File(baseFilesDir, rel).canonicalPath }.getOrNull()?.let { protectedCanon.add(it) }
        }
        inFlightPaths.forEach { rel ->
            runCatching { File(baseFilesDir, rel).canonicalPath }.getOrNull()?.let { protectedCanon.add(it) }
        }

        val sorted = files.sortedBy { it.lastModified() }
        val removed = mutableListOf<String>()
        for (file in sorted) {
            if (totalBytes <= targetBytes) break
            val canon = runCatching { file.canonicalPath }.getOrNull() ?: continue
            if (canon in protectedCanon) continue
            val len = file.length()
            if (runCatching { file.delete() }.getOrDefault(false)) {
                totalBytes -= len
                removed.add("$DIR_NAME/${file.name}")
            }
        }
        return removed
    }

    private fun writeAtomically(relativePath: String, bytes: ByteArray) {
        if (!illustrationDir.exists()) {
            illustrationDir.mkdirs()
        }
        val target = File(baseFilesDir, relativePath)
        if (target.isFile && target.length() == bytes.size.toLong()) {
            runCatching { target.setLastModified(clockMs()) }
            return
        }
        val tmp = File(illustrationDir, "${target.name}.tmp")
        tmp.writeBytes(bytes)
        if (target.exists()) {
            target.delete()
        }
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
        runCatching { target.setLastModified(clockMs()) }
    }

    companion object {
        private const val DIR_NAME = "poem_illustrations"
        private const val MAX_ILLUSTRATION_BYTES = 1_572_864
        private const val RECENT_WRITE_GRACE_MS = 60_000L
        private val SAFE_CODE_RE = Regex("^[A-Z0-9_-]{1,32}$")
        private val SHA256_RE = Regex("^[a-f0-9]{64}$")

        private fun mimeToExtension(mimeType: String): String? = when (mimeType.lowercase()) {
            "image/jpeg", "image/jpg" -> "jpg"
            "image/png" -> "png"
            "image/webp" -> "webp"
            else -> null
        }

        internal fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun defaultBitmapBoundsCheck(bytes: ByteArray): Boolean {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            return opts.outWidth > 0 && opts.outHeight > 0
        }
    }
}

class PoemIllustrationStorage(context: Context) :
    IllustrationStorage by FileIllustrationStorage(context.applicationContext.filesDir)
