package com.niconn.service

import com.niconn.protocol.NkOps
import com.niconn.protocol.PtpDataCodec
import com.niconn.protocol.PtpIpSession
import com.niconn.protocol.SessionInfo

/** 已插入相机的存储卡信息（GetStorageInfo 0x1005 解析后的展示模型）。 */
data class StorageCardInfo(
    val storageId: Int,
    val volumeLabel: String? = null,
    val maxCapacityBytes: Long = 0L,
    val freeSpaceBytes: Long = 0L,
    /** 卡内当前照片张数（GetNumObjects 统计图像对象；查询失败为 null）。 */
    val photoCount: Long? = null,
    val locked: Boolean = false,
) {
    /** 已用容量 = 总容量 - 剩余容量。 */
    val usedBytes: Long get() = (maxCapacityBytes - freeSpaceBytes).coerceAtLeast(0L)
}

/** 连接完成后读取到的相机状态信息（型号 / 固件来自 DeviceInfo，其余来自属性/存储/最新照片 EXIF）。 */
data class CameraDetails(
    val model: String? = null,
    val firmwareVersion: String? = null,
    val serialNumber: String? = null,
    val shutterCount: Long? = null,
    val batteryPercent: Int? = null,
    val storageCards: List<StorageCardInfo> = emptyList(),
    val storageLoaded: Boolean = false,
    /** 已查询存储卡但读取失败（区别于正常返回空列表的「未插卡」）。 */
    val storageFailed: Boolean = false,
    val lensModel: String? = null,
    val lensMounted: Boolean? = null,
    val loading: Boolean = true,
) {
    companion object {
        /** 先用 GetDeviceInfo 结果初始化；其余字段由 [CameraInfoController] 异步补齐。 */
        fun fromSession(info: SessionInfo): CameraDetails {
            val device = info.deviceInfo
            return CameraDetails(
                model = NikonNames.formatModel(device?.manufacturer, device?.model)
                    ?: NikonNames.formatModelFromSerial(info.modelSerial),
                firmwareVersion = device?.deviceVersion,
                serialNumber = NikonNames.formatSerial(device?.serialNumber)
                    ?: info.modelSerial.takeIf { it.isNotBlank() },
                loading = true,
            )
        }
    }
}

/** 当前镜头（LensID 映射结果）。 */
data class LensInfo(
    val mounted: Boolean? = null,
    val model: String? = null,
    val lensId: Int? = null,
)

/**
 * 连接后的相机信息读取：
 * - 电量：GetDevicePropValue 0x5001（UINT8）
 * - SD 卡：GetVendorStorageIDs 0x9209（回退 GetStorageIDs 0x1004）+ GetStorageInfo 0x1005
 * - 镜头：LensSort 0xD0E1 / LensID 0xD0E0（映射见 [NikonNames]）
 * - 快门次数 / 镜头兜底：最新 JPEG/NEF 头部 EXIF（不下载整张文件）
 */
class CameraInfoController(private val session: PtpIpSession) {
    private val props = DevicePropController(session)

    suspend fun readBatteryPercent(): Int? {
        val raw = runCatching { props.read(PropSpecs.BATTERY) }.getOrNull() ?: return null
        return raw.toInt().takeIf { it in 0..100 }
    }

    /** 返回 null 表示存储卡查询失败；空列表表示正常响应但未插卡。 */
    suspend fun readStorageCards(): List<StorageCardInfo>? {
        val ids = readStorageIds() ?: return null
        if (ids.isEmpty()) return emptyList()
        val cards = ids.distinct().mapNotNull { storageId ->
            val response = runCatching {
                session.sendCommand(NkOps.GetStorageInfo, listOf(storageId))
            }.getOrNull() ?: return@mapNotNull null
            if (response.code != NkOps.OK) {
                com.niconn.AppLog.d(
                    "INFO",
                    "storageInfo id=0x%08X code=0x%04X".format(storageId, response.code),
                )
                return@mapNotNull null
            }
            val parsed = PtpDataCodec.parseStorageInfo(response.data) ?: return@mapNotNull null
            val max = parsed.maxCapacity.coerceAtLeast(0L)
            StorageCardInfo(
                storageId = storageId,
                volumeLabel = parsed.volumeLabel,
                maxCapacityBytes = max,
                freeSpaceBytes = parsed.freeSpaceInBytes.coerceIn(0L, if (max > 0) max else Long.MAX_VALUE),
                photoCount = readObjectCount(storageId),
                locked = parsed.locked,
            )
        }
        return cards.takeIf { it.isNotEmpty() }
    }

    /**
     * 卡内当前照片张数：
     * 1) GetNumObjects(0x1006) 参数 [StorageID, 0xFFFFFFFF, 0]（所有图像格式、所有目录），
     *    数量在 type7 响应参数中返回（个别固件放在数据阶段，做兼容）。
     * 2) 失败时回退统计 JPEG / NEF / HEIF 的 GetObjectHandles 去重并集。
     */
    private suspend fun readObjectCount(storageId: Int): Long? {
        val response = runCatching {
            session.sendCommand(NkOps.GetNumObjects, listOf(storageId, ALL, 0))
        }.getOrNull()
        if (response?.code == NkOps.OK) {
            response.params.firstOrNull()?.let { return it and 0xFFFFFFFFL }
            if (response.data.size >= 4) return readLittleEndianUInt(response.data, 0)
        }
        var anyOk = false
        val handles = HashSet<Int>()
        for (format in IMAGE_FORMATS) {
            val result = runCatching {
                session.sendCommand(NkOps.GetObjectHandles, listOf(storageId, format, 0))
            }.getOrNull() ?: continue
            if (result.code == NkOps.OK) {
                anyOk = true
                handles += PtpDataCodec.parseObjectHandles(result.data)
            }
        }
        return if (anyOk) handles.size.toLong() else null
    }

    private fun readLittleEndianUInt(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 0 until 4) value = value or ((data[offset + i].toLong() and 0xFF) shl (8 * i))
        return value
    }

    /** null = 两个 ID 查询命令都失败；空列表 = 相机正常响应但没有可用卡槽。 */
    private suspend fun readStorageIds(): List<Int>? {
        var queriedOk = false
        // GetVendorStorageIDs 只返回真实可用的卡槽；不支持/为空时回退标准 GetStorageIDs。
        val vendor = runCatching { session.sendCommand(NkOps.GetVendorStorageIDs) }.getOrNull()
        if (vendor?.code == NkOps.OK) {
            queriedOk = true
            val ids = PtpDataCodec.parseStorageIds(vendor.data).filter { isValidStorageId(it) }
            if (ids.isNotEmpty()) return ids
        }
        val standard = runCatching { session.sendCommand(NkOps.GetStorageIDs) }.getOrNull()
        if (standard?.code == NkOps.OK) {
            queriedOk = true
            val ids = PtpDataCodec.parseStorageIds(standard.data).filter { isValidStorageId(it) }
            if (ids.isNotEmpty()) return ids
        }
        return if (queriedOk) emptyList() else null
    }

    /** 0 与 0x00010000（卡未插入 / 正在格式化 / 电量耗尽）都不是可用存储卡。 */
    private fun isValidStorageId(id: Int): Boolean = id != 0 && id != 0x00010000

    suspend fun readLens(): LensInfo {
        val sort = runCatching { props.read(PropSpecs.LENS_SORT) }.getOrNull()
        val lensId = runCatching { props.read(PropSpecs.LENS_ID) }.getOrNull()
        val mounted = when {
            sort != null -> sort != 0L
            lensId != null -> lensId != 0L
            else -> null
        }
        val knownId = lensId?.takeIf { it != 0L }
        val mapped = knownId
            ?.takeIf { mounted != false }
            ?.toInt()
            ?.let { NikonNames.lensName(it) }
        return LensInfo(mounted = mounted, model = mapped, lensId = knownId?.toInt())
    }

    /**
     * 取最新一张照片（优先 JPEG/NEF 中句柄最大者）的头部若干 KB，解析 Nikon MakerNote：
     * 快门次数 0x00A7 与 LensModel 0xA434。卡内无照片或格式不支持时返回 null。
     */
    internal suspend fun readLatestImageExif(): NikonImageExif? {
        val handles = EXIF_FORMATS.flatMap { format ->
            runCatching {
                val response = session.sendCommand(
                    NkOps.GetObjectHandles,
                    listOf(ALL, format, 0),
                )
                if (response.code == NkOps.OK) PtpDataCodec.parseObjectHandles(response.data) else emptyList()
            }.getOrDefault(emptyList())
        }.distinct().sortedDescending()
        if (handles.isEmpty()) return null

        for (handle in handles.take(MAX_PHOTO_CANDIDATES)) {
            val infoResponse = runCatching {
                session.sendCommand(NkOps.GetObjectInfo, listOf(handle))
            }.getOrNull() ?: continue
            if (infoResponse.code != NkOps.OK) continue
            val objectInfo = PtpDataCodec.parseObjectInfo(infoResponse.data) ?: continue
            val size = objectInfo.compressedSize
            if (size <= 0L) continue
            val want = minOf(size, EXIF_PROBE_BYTES.toLong()).toInt()
            val prefix = readPrefix(handle, want) ?: continue
            val parsed = NikonExifReader.parse(prefix)
            if (parsed != null) return parsed
        }
        return null
    }

    private suspend fun readPrefix(handle: Int, length: Int): ByteArray? {
        if (length <= 0) return null
        val partialEx = runCatching {
            session.sendCommand(NkOps.GetPartialObjectEx, listOf(handle, 0, 0, length, 0))
        }.getOrNull()
        if (partialEx?.code == NkOps.OK && partialEx.data.isNotEmpty()) return partialEx.data
        val partial = runCatching {
            session.sendCommand(NkOps.GetPartialObject, listOf(handle, 0, length))
        }.getOrNull()
        return partial?.takeIf { it.code == NkOps.OK }?.data?.takeIf { it.isNotEmpty() }
    }

    private companion object {
        const val ALL = -1
        const val MAX_PHOTO_CANDIDATES = 3
        const val EXIF_PROBE_BYTES = 256 * 1024
        val EXIF_FORMATS = listOf(0x3801, 0x3000, 0x3800) // JPEG / NEF
        val IMAGE_FORMATS = EXIF_FORMATS + 0xB200 // + HEIF
    }
}
