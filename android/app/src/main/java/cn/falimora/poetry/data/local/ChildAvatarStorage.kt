package cn.falimora.poetry.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.media.ExifInterface
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import kotlin.math.min

data class SavedAvatar(
    val relativePath: String,
    val sha256: String
)

interface AvatarStorage {
    suspend fun saveFromPickedUri(uri: Uri): Result<SavedAvatar>
    suspend fun saveRemoteBytes(bytes: ByteArray, expectedSha256: String?): SavedAvatar?
    fun readBytes(relativePath: String?): ByteArray?
    fun resolveFile(relativePath: String?): File?
    fun deleteAvatarFile(relativePath: String?)
    fun cleanupUnusedFiles(keepRelativePath: String?)
}

class ChildAvatarStorage(context: Context) : AvatarStorage {
    private val appContext = context.applicationContext
    private val avatarDir = File(appContext.filesDir, AVATAR_DIR_NAME)

    private fun openUriStream(uri: Uri): java.io.InputStream? {
        val resolver = appContext.contentResolver
        return runCatching { resolver.openInputStream(uri) }.getOrNull()
            ?: runCatching { resolver.openAssetFileDescriptor(uri, "r")?.createInputStream() }.getOrNull()
    }

    override suspend fun saveFromPickedUri(uri: Uri): Result<SavedAvatar> = withContext(Dispatchers.IO) {
        runCatching {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsStream = openUriStream(uri) ?: error("无法读取所选图片")
            boundsStream.use { stream ->
                // inJustDecodeBounds = true 时 decodeStream 固定返回 null，仅填充 outWidth/outHeight
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }

            val srcW = boundsOpts.outWidth
            val srcH = boundsOpts.outHeight
            if (srcW <= 0 || srcH <= 0) {
                error("图片格式不受支持或已损坏")
            }

            val orientation = openUriStream(uri)?.use { stream ->
                runCatching {
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL

            val sampleSize = computeInSampleSize(srcW, srcH, MAX_DECODE_SHORT_SIDE)
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decodeStream = openUriStream(uri) ?: error("无法读取所选图片")
            val sampledBitmap = decodeStream.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: error("解码图片失败")

            var orientedBitmap: Bitmap? = null
            var squaredBitmap: Bitmap? = null
            try {
                orientedBitmap = applyExifOrientation(sampledBitmap, orientation)
                squaredBitmap = centerCropAndScaleToAvatar(orientedBitmap, AVATAR_SIZE_PX)
                val jpegBytes = compressJpegWithinLimit(squaredBitmap, MAX_LOCAL_JPEG_BYTES)
                    ?: error("图片压缩后仍超出体积限制，请换一张图片")
                val sha256 = sha256Hex(jpegBytes)
                val relPath = writeAtomically(jpegBytes, sha256)
                SavedAvatar(relativePath = relPath, sha256 = sha256)
            } finally {
                if (squaredBitmap != null && squaredBitmap !== orientedBitmap && squaredBitmap !== sampledBitmap) {
                    squaredBitmap.recycle()
                }
                if (orientedBitmap != null && orientedBitmap !== sampledBitmap) {
                    orientedBitmap.recycle()
                }
                if (!sampledBitmap.isRecycled) {
                    sampledBitmap.recycle()
                }
            }
        }
    }

    override suspend fun saveRemoteBytes(bytes: ByteArray, expectedSha256: String?): SavedAvatar? =
        withContext(Dispatchers.IO) {
            if (bytes.isEmpty() || bytes.size > MAX_REMOTE_AVATAR_BYTES) return@withContext null
            val actualSha = sha256Hex(bytes)
            if (expectedSha256 != null && !actualSha.equals(expectedSha256, ignoreCase = true)) {
                return@withContext null
            }
            // 基本可解码校验（避免异常字节流写盘）
            val checkOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, checkOpts)
            if (checkOpts.outWidth <= 0 || checkOpts.outHeight <= 0) {
                return@withContext null
            }
            val relPath = writeAtomically(bytes, actualSha)
            SavedAvatar(relativePath = relPath, sha256 = actualSha)
        }

    override fun readBytes(relativePath: String?): ByteArray? {
        val file = resolveFile(relativePath) ?: return null
        return runCatching { file.readBytes() }.getOrNull()
    }

    override fun resolveFile(relativePath: String?): File? {
        if (relativePath.isNullOrBlank()) return null
        val candidate = File(appContext.filesDir, relativePath).canonicalFile
        val root = avatarDir.canonicalFile
        if (!candidate.path.startsWith(root.path + File.separator)) return null
        return candidate.takeIf { it.isFile && it.length() > 0L }
    }

    override fun deleteAvatarFile(relativePath: String?) {
        val file = resolveFile(relativePath) ?: return
        runCatching { file.delete() }
    }

    override fun cleanupUnusedFiles(keepRelativePath: String?) {
        if (!avatarDir.exists()) return
        val keepFile = keepRelativePath?.let { File(appContext.filesDir, it).canonicalPath }
        avatarDir.listFiles()?.forEach { f ->
            if (f.isFile && f.canonicalPath != keepFile) {
                runCatching { f.delete() }
            }
        }
    }

    private fun writeAtomically(bytes: ByteArray, sha256: String): String {
        if (!avatarDir.exists()) {
            avatarDir.mkdirs()
        }
        val fileName = "child_avatar_${sha256.take(12)}.jpg"
        val target = File(avatarDir, fileName)
        if (target.isFile && target.length() == bytes.size.toLong()) {
            return "$AVATAR_DIR_NAME/$fileName"
        }
        val tmp = File(avatarDir, "$fileName.tmp")
        tmp.writeBytes(bytes)
        if (target.exists()) {
            target.delete()
        }
        if (!tmp.renameTo(target)) {
            target.writeBytes(bytes)
            tmp.delete()
        }
        return "$AVATAR_DIR_NAME/$fileName"
    }

    companion object {
        private const val AVATAR_DIR_NAME = "avatars"
        private const val AVATAR_SIZE_PX = 256
        private const val MAX_DECODE_SHORT_SIDE = 512
        private const val MAX_LOCAL_JPEG_BYTES = 200 * 1024
        private const val MAX_REMOTE_AVATAR_BYTES = 256 * 1024
        private const val XUAN_PAPER_BG_COLOR = 0xFFFFFDF6.toInt()

        internal fun computeInSampleSize(width: Int, height: Int, targetShortSide: Int): Int {
            var inSampleSize = 1
            val shortSide = min(width, height)
            while (shortSide / (inSampleSize * 2) >= targetShortSide) {
                inSampleSize *= 2
            }
            return inSampleSize.coerceAtLeast(1)
        }

        internal fun sha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                    matrix.setRotate(180f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.setRotate(90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.setRotate(-90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
                else -> return bitmap
            }
            return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }

        private fun centerCropAndScaleToAvatar(src: Bitmap, targetSize: Int): Bitmap {
            val side = min(src.width, src.height)
            val left = (src.width - side) / 2
            val top = (src.height - side) / 2
            val srcRect = Rect(left, top, left + side, top + side)
            val dstRect = Rect(0, 0, targetSize, targetSize)

            val output = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            // 先铺宣纸浅底，防止透明 PNG 转 JPEG 变黑底
            canvas.drawColor(Color.rgb(Color.red(XUAN_PAPER_BG_COLOR), Color.green(XUAN_PAPER_BG_COLOR), Color.blue(XUAN_PAPER_BG_COLOR)))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(src, srcRect, dstRect, paint)
            return output
        }

        private fun compressJpegWithinLimit(bitmap: Bitmap, maxBytes: Int): ByteArray? {
            val qualities = intArrayOf(85, 75, 65, 55)
            val out = ByteArrayOutputStream()
            for (q in qualities) {
                out.reset()
                if (bitmap.compress(Bitmap.CompressFormat.JPEG, q, out) && out.size() <= maxBytes) {
                    return out.toByteArray()
                }
            }
            return null
        }
    }
}
