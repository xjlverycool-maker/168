package com.trackr.core.data.city

import com.trackr.core.model.CityUpdateDefaults
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.ByteString.Companion.toByteString
import okio.FileSystem
import okio.Path.Companion.toPath

/**
 * 城市快照文件存储：只写 App 私有目录（Android `filesDir/city_snapshots`，iOS Application Support 私有目录），
 * 绝不读写打包资源 / 公共目录，也不触碰随包基线。
 *
 * 写入流程：先写同目录临时文件 `.tmp`，再 `atomicMove` 原子替换目标文件；失败时清理临时文件。
 * 所有 IO 走可注入的 [ioDispatcher]，不阻塞主线程。校验和使用 Okio 的 SHA-256（多平台）。
 */
class CitySnapshotFileStore(
    private val directory: String,
    private val fileSystem: FileSystem = FileSystem.SYSTEM,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.Default
) : CitySnapshotStore {
    data class Written(val fileName: String, val sizeBytes: Long, val sha256: String)

    override fun sha256Hex(bytes: ByteArray): String = bytes.toByteString().sha256().hex()

    override fun sha256Hex(text: String): String = sha256Hex(text.encodeToByteArray())

    /** 原子写入一份快照文件；返回实际大小与 SHA-256 */
    override suspend fun write(fileName: String, content: String): Result<Written> = withContext(ioDispatcher) {
        runCatching {
            require(isSafeFileName(fileName)) { "非法快照文件名" }
            val dir = directory.toPath()
            fileSystem.createDirectories(dir)
            val target = "$directory/$fileName".toPath()
            val temp = "$directory/$fileName.tmp".toPath()
            val bytes = content.encodeToByteArray()
            try {
                fileSystem.write(temp) { write(bytes) }
                fileSystem.atomicMove(temp, target)
            } catch (t: Throwable) {
                runCatching { if (fileSystem.exists(temp)) fileSystem.delete(temp) }.let { }
                throw t
            }
            Written(fileName, bytes.size.toLong(), sha256Hex(bytes))
        }
    }

    /** 读取一份快照文件文本（有大小上限） */
    override suspend fun read(
        fileName: String,
        maxBytes: Int
    ): Result<String> = withContext(ioDispatcher) {
        runCatching {
            require(isSafeFileName(fileName)) { "非法快照文件名" }
            val path = "$directory/$fileName".toPath()
            val metadata = fileSystem.metadataOrNull(path)
            if (metadata == null || !metadata.isRegularFile) {
                throw IllegalArgumentException("快照文件不存在")
            }
            val size = metadata.size
            if (size != null && size > maxBytes.toLong()) {
                throw IllegalArgumentException("快照文件超过大小上限")
            }
            fileSystem.read(path) { readByteArray().decodeToString() }
        }
    }

    override suspend fun delete(fileName: String) {
        if (!isSafeFileName(fileName)) return
        withContext(ioDispatcher) {
            runCatching {
                val path = "$directory/$fileName".toPath()
                if (fileSystem.exists(path)) fileSystem.delete(path)
            }
        }
    }

    override suspend fun exists(fileName: String): Boolean {
        if (!isSafeFileName(fileName)) return false
        return withContext(ioDispatcher) {
            runCatching { fileSystem.exists("$directory/$fileName".toPath()) }.getOrDefault(false)
        }
    }

    private fun isSafeFileName(fileName: String): Boolean =
        fileName.isNotEmpty() && fileName.length <= 120 &&
            fileName.matches(Regex("[A-Za-z0-9._-]+")) && !fileName.contains("..")
}

/** 快照文件存储接口（Koin 面向接口注册；测试可替换为内存 / 临时目录实现） */
interface CitySnapshotStore {
    fun sha256Hex(bytes: ByteArray): String
    fun sha256Hex(text: String): String
    suspend fun write(fileName: String, content: String): Result<CitySnapshotFileStore.Written>
    suspend fun read(fileName: String, maxBytes: Int = CityUpdateDefaults.MAX_RESPONSE_BYTES * 2): Result<String>
    suspend fun delete(fileName: String)
    suspend fun exists(fileName: String): Boolean
}
