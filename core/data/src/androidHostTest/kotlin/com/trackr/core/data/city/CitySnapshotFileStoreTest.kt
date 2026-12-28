package com.trackr.core.data.city

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 快照文件存储：私有目录写入、临时文件 + 原子替换、文件名安全校验、读取大小上限与 SHA-256。 */
class CitySnapshotFileStoreTest {

    private fun tempDir(): File = Files.createTempDirectory("trackr-city-snapshots").toFile()

    @Test
    fun write_read_replace_delete() = runBlocking {
        val dir = tempDir()
        try {
            val store = CitySnapshotFileStore(dir.absolutePath, ioDispatcher = Dispatchers.IO)
            val first = store.write("city_snapshot_snap-1.json", """{"a":1}""").getOrThrow()
            assertEquals("city_snapshot_snap-1.json", first.fileName)
            assertEquals("""{"a":1}""".encodeToByteArray().size.toLong(), first.sizeBytes)
            assertEquals(store.sha256Hex("""{"a":1}"""), first.sha256)
            assertEquals("""{"a":1}""", store.read("city_snapshot_snap-1.json").getOrThrow())
            assertTrue(store.exists("city_snapshot_snap-1.json"))
            // 临时文件不留在目录里
            assertFalse(File(dir, "city_snapshot_snap-1.json.tmp").exists())

            // 再次写入同名文件：原子替换成新内容
            val second = store.write("city_snapshot_snap-1.json", """{"a":22}""").getOrThrow()
            assertNotEquals(first.sha256, second.sha256)
            assertEquals("""{"a":22}""", store.read("city_snapshot_snap-1.json").getOrThrow())
            assertEquals(1, dir.listFiles()?.size)

            store.delete("city_snapshot_snap-1.json")
            assertFalse(store.exists("city_snapshot_snap-1.json"))
            assertTrue(store.read("city_snapshot_snap-1.json").isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unsafeFileNames_rejected() = runBlocking {
        val dir = tempDir()
        try {
            val store = CitySnapshotFileStore(dir.absolutePath, ioDispatcher = Dispatchers.IO)
            for (name in listOf("../escape.json", "a/b.json", "a\\b.json", "", "a".repeat(121) + ".json")) {
                assertTrue("应拒绝 $name", store.write(name, "{}").isFailure)
                assertTrue("应拒绝读取 $name", store.read(name).isFailure)
                assertFalse(store.exists(name))
            }
            assertFalse(store.write("..", "{}").isSuccess)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun read_rejectsOversizedFile() = runBlocking {
        val dir = tempDir()
        try {
            val store = CitySnapshotFileStore(dir.absolutePath, ioDispatcher = Dispatchers.IO)
            File(dir, "city_snapshot_big.json").writeText("x".repeat(4096))
            val result = store.read("city_snapshot_big.json", maxBytes = 1024)
            assertTrue(result.isFailure)
            assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("上限"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun sha256_isStable() = runBlocking {
        val dir = tempDir()
        try {
            val store = CitySnapshotFileStore(dir.absolutePath, ioDispatcher = Dispatchers.IO)
            // 已知 SHA-256("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                store.sha256Hex("abc")
            )
            assertEquals(store.sha256Hex("内容"), store.sha256Hex("内容".encodeToByteArray()))
        } finally {
            dir.deleteRecursively()
        }
    }
}
