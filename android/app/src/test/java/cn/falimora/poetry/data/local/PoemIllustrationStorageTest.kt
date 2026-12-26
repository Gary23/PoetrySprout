package cn.falimora.poetry.data.local

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class PoemIllustrationStorageTest {

    @Test
    fun `saveRemoteBytes validates sha256 size and image validity`() = runBlocking {
        val dir = Files.createTempDirectory("illu-storage-test").toFile()
        try {
            val storage = FileIllustrationStorage(dir, isValidImageBytes = { bytes ->
                bytes.size >= 4 && bytes[0] == 0xFF.toByte()
            })
            val validBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
            val sha = FileIllustrationStorage.sha256Hex(validBytes)

            val saved = storage.saveRemoteBytes("DBJ-001", 0, validBytes, sha, "image/jpeg")
            assertNotNull(saved)
            assertTrue(storage.resolveFile(saved!!.relativePath)?.exists() == true)

            // sha 不匹配拒绝
            assertNull(storage.saveRemoteBytes("DBJ-001", 0, validBytes, "0".repeat(64), "image/jpeg"))
            // 损坏字节拒绝
            val badBytes = byteArrayOf(0x00, 0x01, 0x02, 0x03)
            assertNull(
                storage.saveRemoteBytes(
                    "DBJ-001",
                    1,
                    badBytes,
                    FileIllustrationStorage.sha256Hex(badBytes),
                    "image/jpeg"
                )
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `resolveFile blocks path traversal`() = runBlocking {
        val dir = Files.createTempDirectory("illu-traversal-test").toFile()
        try {
            val avatarDir = File(dir, "avatars").apply { mkdirs() }
            File(avatarDir, "secret.jpg").writeText("avatar")
            val storage = FileIllustrationStorage(dir, isValidImageBytes = { true })

            assertNull(storage.resolveFile("../avatars/secret.jpg"))
            assertNull(storage.resolveFile("avatars/secret.jpg"))
            assertNull(storage.resolveFile("poem_illustrations/../avatars/secret.jpg"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `cleanupUnusedFiles deletes stale files while sparing inFlight and recent files`() = runBlocking {
        val dir = Files.createTempDirectory("illu-cleanup-test").toFile()
        try {
            var fakeClock = 1_000_000L
            val storage = FileIllustrationStorage(
                baseFilesDir = dir,
                clockMs = { fakeClock },
                isValidImageBytes = { true }
            )
            val b0 = byteArrayOf(1, 2, 3, 4)
            val b1 = byteArrayOf(5, 6, 7, 8)
            val b2 = byteArrayOf(9, 10, 11, 12)
            val s0 = storage.saveRemoteBytes("DBJ-001", 0, b0, FileIllustrationStorage.sha256Hex(b0), "image/jpeg")!!
            val s1 = storage.saveRemoteBytes("DBJ-001", 1, b1, FileIllustrationStorage.sha256Hex(b1), "image/jpeg")!!

            // 模拟过了 2 分钟（已超出 60s 宽限），且解除 inFlight（模拟回写完成后的旧图 s1）
            storage.unmarkInFlight(s0.relativePath)
            storage.unmarkInFlight(s1.relativePath)
            fakeClock += 120_000L

            // s2 刚刚写入磁盘但尚未写入 DB（模拟在途下载竞态窗口）
            val s2 = storage.saveRemoteBytes("DBJ-001", 2, b2, FileIllustrationStorage.sha256Hex(b2), "image/jpeg")!!

            // 此时 validRelativePaths 只含 s0，不含旧图 s1，也还不含尚未写库的 s2
            storage.cleanupUnusedFiles(validRelativePaths = setOf(s0.relativePath))

            // s0 在 DB 中保留；s1 过时且超时被删除；s2 受 inFlight & 60s 宽限保护不被误删
            assertNotNull(storage.resolveFile(s0.relativePath))
            assertNull(storage.resolveFile(s1.relativePath))
            assertNotNull(storage.resolveFile(s2.relativePath))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `trimToQuota evicts oldest unprotected files only`() = runBlocking {
        val dir = Files.createTempDirectory("illu-lru-test").toFile()
        try {
            var fakeClock = 10_000L
            val storage = FileIllustrationStorage(
                baseFilesDir = dir,
                clockMs = { fakeClock },
                isValidImageBytes = { true }
            )
            val b0 = ByteArray(100) { 1 }
            val b1 = ByteArray(100) { 2 }
            val b2 = ByteArray(100) { 3 }

            val s0 = storage.saveRemoteBytes("DBJ-001", 0, b0, FileIllustrationStorage.sha256Hex(b0), "image/jpeg")!!
            fakeClock += 10_000L
            val s1 = storage.saveRemoteBytes("DBJ-002", 0, b1, FileIllustrationStorage.sha256Hex(b1), "image/jpeg")!!
            fakeClock += 10_000L
            val s2 = storage.saveRemoteBytes("DBJ-003", 0, b2, FileIllustrationStorage.sha256Hex(b2), "image/jpeg")!!

            storage.unmarkInFlight(s0.relativePath)
            storage.unmarkInFlight(s1.relativePath)
            storage.unmarkInFlight(s2.relativePath)

            // 保护最老的 s0，淘汰应跳过 s0 并删掉次老的 s1
            val removed = storage.trimToQuota(
                maxBytes = 250L,
                targetBytes = 200L,
                protectedRelativePaths = setOf(s0.relativePath)
            )
            assertEquals(listOf(s1.relativePath), removed)
            assertNotNull(storage.resolveFile(s0.relativePath))
            assertNull(storage.resolveFile(s1.relativePath))
            assertNotNull(storage.resolveFile(s2.relativePath))
        } finally {
            dir.deleteRecursively()
        }
    }
}
