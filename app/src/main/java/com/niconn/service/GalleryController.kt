package com.niconn.service

import com.niconn.protocol.HighSpeedDownload
import com.niconn.protocol.NkOps
import com.niconn.protocol.PtpDataCodec
import com.niconn.protocol.PtpIpSession
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/** 单个对象下载结果：成功 / 用户取消 / 失败。 */
enum class DownloadOutcome { SUCCESS, CANCELLED, FAILED }

/**
 * 相册控制器：对象句柄列表、缩略图、预览、分段读取与流式下载。
 * 命令码/数据结构见 Z50II MTP 规范 6.2.1 / 6.2.3 / 6.2.6。
 */
class GalleryController(
    private val session: PtpIpSession,
    /** 达到该大小的对象优先走 GetPartialObjectHighSpeed 整文件下载。 */
    private val highSpeedThreshold: Long = 8L * 1024 * 1024,
) {
    private var rawLogged = false
    private var errorLogged = false
    private var fhdUnsupported = false
    private var partialUnsupported = false

    suspend fun listHandles(): List<Int> {
        val response = session.sendCommand(
            NkOps.GetObjectHandles,
            listOf(0xFFFFFFFF.toInt(), 0xFFFFFFFF.toInt(), 0),
        )
        if (response.code != NkOps.OK) return emptyList()
        return PtpDataCodec.parseObjectHandles(response.data)
    }

    /**
     * 按格式过滤获取句柄（格式角标用）。
     * 真机实测：Parameter3 必须传 0（全部目录）；传 0xFFFFFFFF 时相机会返回空列表。
     */
    suspend fun listHandlesFor(format: Int): List<Int> {
        val response = session.sendCommand(
            NkOps.GetObjectHandles,
            listOf(0xFFFFFFFF.toInt(), format, 0),
        )
        if (response.code != NkOps.OK) return emptyList()
        return PtpDataCodec.parseObjectHandles(response.data)
    }

    /**
     * 一次性获取全部句柄的格式（角标用）：3 次按格式过滤的 GetObjectHandles
     * 取代逐张 GetObjectInfo，每张省一个往返。
     */
    suspend fun formatByHandle(): Map<Int, Int> =
        IMAGE_FORMATS.flatMap { format ->
            listHandlesFor(format).map { it to format }
        }.toMap()

    suspend fun loadThumb(handle: Int): ByteArray? =
        session.sendCommand(NkOps.GetThumb, listOf(handle))
            .takeIf { it.code == NkOps.OK }
            ?.data

    /**
     * 大预览（规范 6.2.3.6，优先级 MPF class1 → VIEW → class2，3:2 照片实际
     * 约 640×424）：只作全屏查看的过渡图。相机明确不支持（0x2005）时回调
     * [onUnsupported]，调用方可跳过后续探测。
     */
    suspend fun loadLargeThumb(handle: Int, onUnsupported: (() -> Unit)? = null): ByteArray? {
        val response = session.sendCommand(NkOps.GetLargeThumb, listOf(handle))
        if (response.code != NkOps.OK) {
            com.niconn.AppLog.d("GAL", "largeThumb code=0x%04X handle=$handle".format(response.code))
            if (response.code == 0x2005 && onUnsupported != null) onUnsupported()
            return null
        }
        return response.data
    }

    /**
     * GetFhdPicture (0x920F)：相机直接返回最大 1920×1080 的 JPEG 画面。
     * 一条命令、小数据量，作为大图默认清晰档；No_FullHD_Present 后本会话不再探测。
     */
    suspend fun loadFhdPicture(handle: Int): ByteArray? {
        if (fhdUnsupported) return null
        val response = session.sendCommand(NkOps.GetFhdPicture, listOf(handle))
        if (response.code == NkOps.OK) return response.data.takeIf { it.isNotEmpty() }
        if (response.code == NkOps.NO_FULLHD_PRESENT || response.code == 0x200A) {
            fhdUnsupported = true
        }
        com.niconn.AppLog.d("GAL", "fhdPicture code=0x%04X handle=$handle".format(response.code))
        return null
    }

    /**
     * GetPartialObjectEx (0x9431) 分段读取 [offset, offset+size)：
     * 64 位偏移/长度，按 4MB 块循环拉取，适合只读 NEF 内嵌 JPEG 范围。
     */
    suspend fun loadRange(
        handle: Int,
        offset: Long,
        size: Long,
        maxChunk: Int = 4 * 1024 * 1024,
    ): ByteArray? {
        if (partialUnsupported || offset < 0 || size <= 0) return null
        val capped = minOf(size, MAX_PARTIAL_RANGE)
        val out = ByteArrayOutputStream(minOf(capped, 256L * 1024).toInt())
        var pos = offset
        var remaining = capped
        while (remaining > 0) {
            val want = minOf(remaining, maxChunk.toLong()).toInt()
            val before = out.size()
            val result = session.sendCommandToStream(
                opcode = NkOps.GetPartialObjectEx,
                params = listOf(
                    handle,
                    pos.toInt(),
                    (pos ushr 32).toInt(),
                    want,
                    0,
                ),
                sink = out,
            )
            if (result.response.code != NkOps.OK) {
                if (out.size() == before) {
                    if (result.response.code == 0x200A || result.response.code == 0x2005) {
                        partialUnsupported = true
                    }
                }
                return null
            }
            val got = result.bytesWritten
            if (got <= 0L) break
            pos += got
            remaining -= got
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    /**
     * 只读 NEF 内嵌预览 JPEG（不下载整张 RAW）：先解析 TIFF IFD 定位偏移，
     * 再仅拉取预览范围。定位或读取失败返回 null，由调用方走流式兜底。
     */
    suspend fun loadEmbeddedPreview(handle: Int, fileSize: Long): ByteArray? {
        if (partialUnsupported || fileSize < 16) return null
        val reader: suspend (Long, Int) -> ByteArray? = { offset, length ->
            loadRange(handle, offset, length.toLong())
        }
        val range = NefPreviewLocator.findPreview(fileSize, reader) ?: return null
        return loadRange(handle, range.offset, range.length)
    }

    /**
     * 流式下载完整对象到 [file]：
     * 大文件优先 GetPartialObjectHighSpeed（application mode + 分块顺序拉取），
     * 失败/不支持时回退 GetObject 流式写入，全程不把整文件放进内存。
     */
    suspend fun downloadImageToFile(
        handle: Int,
        file: File,
        onProgress: ((downloaded: Long, total: Long) -> Unit)? = null,
        isCancelled: () -> Boolean = { false },
    ): DownloadOutcome {
        if (isCancelled()) return DownloadOutcome.CANCELLED
        val info = objectInfo(handle)
        val total = info?.compressedSize?.takeIf { it > 0 && it != 0xFFFFFFFFL }
        if (total != null && total >= highSpeedThreshold && highSpeedThreshold > 0) {
            FileOutputStream(file).use { out ->
                val result = session.downloadHighSpeed(
                    handle = handle,
                    totalSize = total,
                    sink = out,
                    onProgress = onProgress,
                    isCancelled = isCancelled,
                )
                if (result is HighSpeedDownload.Success && result.bytesWritten == total) {
                    com.niconn.AppLog.d("GAL", "highSpeed ok handle=$handle bytes=${result.bytesWritten}")
                    return DownloadOutcome.SUCCESS
                }
                if (result is HighSpeedDownload.Cancelled) {
                    com.niconn.AppLog.d("GAL", "highSpeed cancelled handle=$handle bytes=${result.bytesWritten}")
                    file.delete()
                    return DownloadOutcome.CANCELLED
                }
                com.niconn.AppLog.d("GAL", "highSpeed fallback handle=$handle result=$result")
            }
            // 丢弃可能的部分数据，整文件回退
            file.delete()
        }
        if (isCancelled()) return DownloadOutcome.CANCELLED
        FileOutputStream(file).use { out ->
            val result = session.sendCommandToStream(
                opcode = NkOps.GetObject,
                params = listOf(handle),
                sink = out,
                onProgress = { written ->
                    onProgress?.invoke(written, total ?: -1L)
                },
                shouldCancel = isCancelled,
            )
            if (result.cancelled) {
                file.delete()
                return DownloadOutcome.CANCELLED
            }
            if (result.response.code != NkOps.OK) {
                file.delete()
                return DownloadOutcome.FAILED
            }
            if (total != null && result.bytesWritten != total) {
                com.niconn.AppLog.d(
                    "GAL",
                    "getObject size mismatch handle=$handle got=${result.bytesWritten} expected=$total",
                )
            }
        }
        return if (file.isFile && file.length() > 0) DownloadOutcome.SUCCESS else DownloadOutcome.FAILED
    }

    /** ObjectInfo 中的 ObjectFormatCode（规范 9.2，偏移 4）。 */
    suspend fun objectFormat(handle: Int): Int? {
        val response = session.sendCommand(NkOps.GetObjectInfo, listOf(handle))
        if (response.code != NkOps.OK) {
            if (!errorLogged) {
                errorLogged = true
                com.niconn.AppLog.d("GAL", "fmt code=0x%04X handle=$handle".format(response.code))
            }
            return null
        }
        response.data?.let { data ->
            if (!rawLogged) {
                rawLogged = true
                com.niconn.AppLog.d("GAL", "raw=" + data.take(96).joinToString("") { "%02x".format(it) })
            }
        }
        return response.data?.let { PtpDataCodec.parseObjectFormat(it) }
    }

    /** 完整 ObjectInfo（文件名/大小/分辨率/拍摄日期）。 */
    suspend fun objectInfo(handle: Int): PtpDataCodec.ObjectInfoData? {
        val response = session.sendCommand(NkOps.GetObjectInfo, listOf(handle))
        if (response.code != NkOps.OK) {
            if (!errorLogged) {
                errorLogged = true
                com.niconn.AppLog.d("GAL", "objInfo code=0x%04X handle=$handle".format(response.code))
            }
            return null
        }
        return response.data
            ?.also { data ->
                if (!rawLogged) {
                    rawLogged = true
                    com.niconn.AppLog.d("GAL", "raw=" + data.take(96).joinToString("") { "%02x".format(it) })
                }
            }
            ?.let { PtpDataCodec.parseObjectInfo(it) }
    }

    /** 兼容旧调用：流式拉取完整对象到内存（仅用于小对象/测试；下载链路不再使用）。 */
    suspend fun loadImage(handle: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val result = session.sendCommandToStream(NkOps.GetObject, listOf(handle), out)
        return if (result.response.code == NkOps.OK) out.toByteArray() else null
    }

    suspend fun delete(handle: Int): Boolean =
        session.sendCommand(NkOps.DeleteObject, listOf(handle)).code == NkOps.OK

    companion object {
        val IMAGE_FORMATS = listOf(0x3801, 0x3000, 0x3800)
        private const val MAX_PARTIAL_RANGE = 64L * 1024 * 1024

        /** ObjectFormatCode → 角标文案（与相册/信息页的命名一致）。 */
        fun formatLabel(format: Int): String? = when (format) {
            0x3000, 0x3800 -> "NEF"
            0x3801 -> "JPEG"
            else -> null
        }
    }
}
