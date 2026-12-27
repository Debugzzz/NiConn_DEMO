package com.niconn.service

import java.io.File

/**
 * 缩略图磁盘缓存：以「相机 + 句柄」为键持久化到 cacheDir，
 * 跨会话/重启复用，避免每次进相册都回源相机。
 *
 * 失效策略：refresh 时拿最新句柄集做校验，一旦缓存里出现相机上已不存在的句柄
 * （卡内有删除，后续句柄可能重排），整册清空重来，宁可慢一次也不串图。
 */
class ThumbCache(
    baseDir: File,
    cameraKey: String,
    rootName: String = ROOT_DIR,
) {
    private val dir = File(File(baseDir, rootName), sanitize(cameraKey))
    private val indexFile = File(dir, INDEX_FILE)
    private val lock = Any()

    /** 缓存文件本体（供 BitmapFactory/ExifInterface 直接按文件解码，避免整份读入内存）。 */
    fun fileFor(handle: Int): File? = synchronized(lock) {
        File(dir, "$handle.jpg").takeIf { it.isFile && it.length() > 0 }
    }

    /** 读取缓存的缩略图 JPEG；未缓存返回 null。 */
    fun load(handle: Int): ByteArray? = synchronized(lock) {
        runCatching { fileFor(handle)?.readBytes() }.getOrNull()
    }

    /** 写入缩略图并登记索引。 */
    fun store(handle: Int, bytes: ByteArray) {
        if (bytes.isEmpty()) return
        synchronized(lock) {
            runCatching {
                dir.mkdirs()
                File(dir, "$handle.jpg").writeBytes(bytes)
                writeIndex(readIndex() + handle)
            }
        }
    }

    /** 从临时文件复制入缓存（大图/预览不经过 ByteArray，直接文件拷贝）。 */
    fun storeFromFile(handle: Int, source: File): Boolean = synchronized(lock) {
        if (!source.isFile || source.length() <= 0) return false
        runCatching {
            dir.mkdirs()
            val target = File(dir, "$handle.jpg")
            val tmp = File(dir, "$handle.jpg.tmp")
            source.inputStream().use { input ->
                tmp.outputStream().use { output -> input.copyTo(output, 64 * 1024) }
            }
            if (!tmp.renameTo(target)) {
                tmp.delete()
                return false
            }
            writeIndex(readIndex() + handle)
            true
        }.getOrDefault(false)
    }

    /** 在缓存目录内创建临时文件（与缓存同分区，避免下载大文件占用其他空间）。 */
    fun createTempFile(prefix: String): File? = synchronized(lock) {
        runCatching {
            dir.mkdirs()
            File.createTempFile(prefix, ".tmp", dir)
        }.getOrNull()
    }

    /** 删除单张缓存（照片被删除后清掉，防同号句柄复用串图）。 */
    fun remove(handle: Int) {
        synchronized(lock) {
            runCatching {
                File(dir, "$handle.jpg").delete()
                File(dir, "$handle.jpg.tmp").delete()
                writeIndex(readIndex() - handle)
            }
        }
    }

    /**
     * 用最新句柄集校验缓存：缓存句柄必须是相机句柄的子集，否则整册清空。
     * 返回后缓存中只保留相机上仍存在的句柄。
     */
    fun retain(handles: Set<Int>) {
        synchronized(lock) {
            val indexed = readIndex()
            if (indexed.isEmpty()) return
            if (indexed.any { it !in handles }) {
                runCatching { dir.deleteRecursively() }
                return
            }
        }
    }

    private fun readIndex(): Set<Int> =
        if (!indexFile.isFile) emptySet()
        else runCatching {
            indexFile.readLines().mapNotNull { it.trim().toIntOrNull() }.toSet()
        }.getOrDefault(emptySet())

    private fun writeIndex(handles: Set<Int>) {
        if (handles.isEmpty()) {
            indexFile.delete()
        } else {
            indexFile.writeText(handles.joinToString("\n"))
        }
    }

    private fun sanitize(key: String): String =
        key.map { if (it.isLetterOrDigit() || it == '_' || it == '-') it else '_' }
            .joinToString("")
            .take(64)
            .ifEmpty { "default" }

    private companion object {
        const val ROOT_DIR = "camera-thumbs"
        const val INDEX_FILE = "index"
    }
}
