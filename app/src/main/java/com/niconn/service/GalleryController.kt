package com.niconn.service

import com.niconn.protocol.NkOps
import com.niconn.protocol.PtpDataCodec
import com.niconn.protocol.PtpIpSession

/**
 * 相册控制器：对象句柄列表、缩略图、原图下载、删除（Z50II MTP 规范 6.2.1）。
 */
class GalleryController(private val session: PtpIpSession) {
    private var rawLogged = false
    private var errorLogged = false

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

    suspend fun loadImage(handle: Int): ByteArray? =
        session.sendCommand(NkOps.GetObject, listOf(handle))
            .takeIf { it.code == NkOps.OK }
            ?.data

    suspend fun delete(handle: Int): Boolean =
        session.sendCommand(NkOps.DeleteObject, listOf(handle)).code == NkOps.OK

    companion object {
        val IMAGE_FORMATS = listOf(0x3801, 0x3000, 0x3800)

        /** ObjectFormatCode → 角标文案（与相册/信息页的命名一致）。 */
        fun formatLabel(format: Int): String? = when (format) {
            0x3000, 0x3800 -> "NEF"
            0x3801 -> "JPEG"
            else -> null
        }
    }
}
