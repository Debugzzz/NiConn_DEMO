package com.niconn.protocol

/**
 * PTP/IP 响应数据解析工具。
 */
object PtpDataCodec {
    /** DeviceInfo 数据集（规范 9.1；GetDeviceInfo 0x1001 响应数据）。 */
    data class DeviceInfoData(
        val manufacturer: String? = null,
        val model: String? = null,
        val deviceVersion: String? = null,
        val serialNumber: String? = null,
        val operationsSupported: List<Int> = emptyList(),
        val devicePropertiesSupported: List<Int> = emptyList(),
    )

    /** StorageInfo 数据集（规范 9.2；GetStorageInfo 0x1005 响应数据）。 */
    data class StorageInfoData(
        val storageType: Int,
        val filesystemType: Int,
        val accessCapability: Int,
        val maxCapacity: Long,
        val freeSpaceInBytes: Long,
        val freeSpaceInImages: Long,
        val storageDescription: String?,
        val volumeLabel: String?,
    ) {
        /** AccessCapability=1 表示存储卡已锁定（只读且不可删除）。 */
        val locked: Boolean get() = accessCapability == 1
    }

    /** ObjectInfo 数据集（规范 9.3；Z50II 实测多字节字段为大端）。 */
    data class ObjectInfoData(
        val format: Int,
        val compressedSize: Long,
        val imageWidth: Int,
        val imageHeight: Int,
        val filename: String?,
        val captureDate: String?,
    )

    /** LiveViewObject 头部的尺寸信息（规范 9.7）。 */
    data class LiveViewInfo(
        val wholeWidth: Int,
        val wholeHeight: Int,
        val imageWidth: Int,
        val imageHeight: Int,
        val displayWidth: Int = 0,
        val displayHeight: Int = 0,
        val displayCenterX: Int = 0,
        val displayCenterY: Int = 0,
    )

    /** LiveViewObject 头部中的 AF 框（规范 9.7，坐标为 Whole size）。 */
    data class AfFrame(
        val hSize: Int,
        val vSize: Int,
        val hCenter: Int,
        val vCenter: Int,
        val wholeWidth: Int,
        val wholeHeight: Int,
        val focusResult: Int,
        val focusDriving: Int,
    ) {
        val valid: Boolean
            get() = hSize > 0 && vSize > 0 && hCenter > 0 && vCenter > 0 &&
                wholeWidth > 0 && wholeHeight > 0
    }

    /** 解析 LiveViewObject 头部（版本 2.1），返回第一个有效 AF 框。 */
    fun parseAfFrame(data: ByteArray): AfFrame? {
        if (data.size < 56) return null
        val wholeWidth = bigEndianUShort(data, 16)
        val wholeHeight = bigEndianUShort(data, 18)
        val focusDriving = data[41].toInt() and 0xFF
        val focusResult = data[42].toInt() and 0xFF
        val afAreaNumber = data[44].toInt() and 0xFF
        if (afAreaNumber <= 0 || wholeWidth <= 0 || wholeHeight <= 0) return null
        return AfFrame(
            hSize = bigEndianUShort(data, 48),
            vSize = bigEndianUShort(data, 50),
            hCenter = bigEndianUShort(data, 52),
            vCenter = bigEndianUShort(data, 54),
            wholeWidth = wholeWidth,
            wholeHeight = wholeHeight,
            focusResult = focusResult,
            focusDriving = focusDriving,
        ).takeIf { it.valid }
    }

    /** 解析 Whole size / 图像尺寸，用于把点按像素坐标换算成 ChangeAfArea 需要的 Whole 坐标。 */
    fun parseViewInfo(data: ByteArray): LiveViewInfo? {
        if (data.size < 32) return null
        // Z50II 实测：LiveViewObject 头部多字节字段为大端（规范文档写小端）
        val wholeWidth = bigEndianUShort(data, 16)
        val wholeHeight = bigEndianUShort(data, 18)
        val imageWidth = bigEndianUShort(data, 28)
        val imageHeight = bigEndianUShort(data, 30)
        if (wholeWidth <= 0 || wholeHeight <= 0 || imageWidth <= 0 || imageHeight <= 0) {
            return null
        }
        val displayWidth = bigEndianUShort(data, 20)
        val displayHeight = bigEndianUShort(data, 22)
        val displayCenterX = bigEndianUShort(data, 24)
        val displayCenterY = bigEndianUShort(data, 26)
        return LiveViewInfo(wholeWidth, wholeHeight, imageWidth, imageHeight, displayWidth, displayHeight, displayCenterX, displayCenterY)
    }

    /**
     * 解析 DeviceInfo 数据集（规范 9.1）：
     * 头部定长字段 + 5 个 UINT16 数组（Ops/Events/Props/CaptureFormats/ImageFormats）
     * + 4 个 PTP 字符串（Manufacturer/Model/DeviceVersion/SerialNumber）。
     * 全部多字节字段为小端；Z50II 抓包实测数组元素为 2 字节。
     */
    fun parseDeviceInfo(data: ByteArray): DeviceInfoData? {
        if (data.size < 12) return null
        val c = Cursor(data)
        c.u16() ?: return null // StandardVersion
        c.u32() ?: return null // VendorExtensionID
        c.u16() ?: return null // VendorExtensionVersion
        c.ptpString() ?: return null // VendorExtensionDesc
        c.u16() ?: return null // FunctionalMode
        val operations = c.u16Array() ?: return null
        c.u16Array() ?: return null // EventsSupported
        val properties = c.u16Array() ?: return null
        c.u16Array() ?: return null // CaptureFormats
        c.u16Array() ?: return null // ImageFormats
        val manufacturer = c.ptpString() ?: return null
        val model = c.ptpString() ?: return null
        val version = c.ptpString() ?: return null
        val serial = c.ptpString() ?: return null
        return DeviceInfoData(
            manufacturer = manufacturer.trim().takeIf { it.isNotEmpty() },
            model = model.trim().takeIf { it.isNotEmpty() },
            deviceVersion = version.trim().takeIf { it.isNotEmpty() },
            serialNumber = serial.trim().takeIf { it.isNotEmpty() },
            operationsSupported = operations,
            devicePropertiesSupported = properties,
        )
    }

    /** GetStorageIDs / GetVendorStorageIDs 响应：NumElement(4LE) + StorageID[](4LE)。 */
    fun parseStorageIds(data: ByteArray): List<Int> = parseObjectHandles(data)

    /**
     * 解析 StorageInfo 数据集（规范 9.2，小端）：
     * StorageType(2) + FilesystemType(2) + AccessCapability(2) +
     * MaxCapacity(8) + FreeSpaceInBytes(8) + FreeSpaceInImages(4) +
     * StorageDescription(PTP String，空为 0x00) + VolumeLabel(PTP String)。
     */
    fun parseStorageInfo(data: ByteArray): StorageInfoData? {
        if (data.size < 27) return null
        val c = Cursor(data)
        val storageType = c.u16() ?: return null
        val filesystemType = c.u16() ?: return null
        val accessCapability = c.u16() ?: return null
        val maxCapacity = c.u64() ?: return null
        val freeSpace = c.u64() ?: return null
        val freeImages = c.u32() ?: return null
        val description = c.ptpString() ?: return null
        val volume = if (c.remaining > 0) c.ptpString() ?: return null else ""
        return StorageInfoData(
            storageType = storageType,
            filesystemType = filesystemType,
            accessCapability = accessCapability,
            maxCapacity = maxCapacity,
            freeSpaceInBytes = freeSpace,
            freeSpaceInImages = freeImages,
            storageDescription = description.trim().takeIf { it.isNotEmpty() },
            volumeLabel = volume.trim().takeIf { it.isNotEmpty() },
        )
    }

    /** GetObjectHandles 响应：NumElement(4LE) + ObjectHandle[NumElement](4LE)。 */
    fun parseObjectHandles(data: ByteArray): List<Int> {
        if (data.size < 4) return emptyList()
        val count = littleEndianInt(data, 0)
        val maxCount = (data.size - 4) / 4
        return (0 until minOf(count, maxCount)).map { littleEndianInt(data, 4 + it * 4) }
    }

    /** ObjectInfo 数据集：StorageID(4) + ObjectFormat(2) + ...（规范 9.2）。 */
    fun parseObjectFormat(data: ByteArray): Int? {
        if (data.size < 6) return null
        // Z50II 实测：ObjectInfo 是小端（与规范一致；LiveView 头部才是大端）
        return littleEndianUShort(data, 4)
    }

    /** 解析 ObjectInfo：固定 52 字节（AssociationDesc=4）+ 文件名/拍摄日期（PTP STRING）。 */
    fun parseObjectInfo(data: ByteArray): ObjectInfoData? {
        if (data.size < 52) return null
        val format = littleEndianUShort(data, 4)
        val size = littleEndianUInt(data, 8)
        val width = littleEndianUInt(data, 26).toInt()
        val height = littleEndianUInt(data, 30).toInt()
        var offset = 52
        fun readUtf16(): String? {
            if (offset >= data.size) return null
            // PTP 规范 9.2 STRING：字符数(1B，含结尾空字符) + UTF-16LE。真机按此格式发送；
            // 长度合法且以 0x0000 结尾时按规范解析，否则回退到裸空终止扫描（Mock/兼容格式）。
            val nChars = data[offset].toInt() and 0xFF
            if (nChars == 0) {
                offset += 1
                return null
            }
            val specEnd = offset + 1 + nChars * 2
            if (specEnd <= data.size &&
                data[specEnd - 2] == 0.toByte() && data[specEnd - 1] == 0.toByte()
            ) {
                val text = String(data, offset + 1, (nChars - 1) * 2, Charsets.UTF_16LE)
                offset = specEnd
                return text.ifBlank { null }
            }
            // 回退：自动判断编码（奇数位为 0x00 → UTF-16LE；否则 ASCII/UTF-8）
            val sampleLen = minOf(48, data.size - offset)
            var utf16 = sampleLen >= 2
            for (i in 1 until sampleLen step 2) {
                if (data[offset + i] != 0.toByte()) {
                    utf16 = false
                    break
                }
            }
            if (utf16) {
                var end = offset
                while (end + 1 < data.size && !(data[end] == 0.toByte() && data[end + 1] == 0.toByte())) {
                    end += 2
                }
                val text = String(data, offset, end - offset, Charsets.UTF_16LE)
                offset = minOf(end + 2, data.size)
                return text.ifBlank { null }
            }
            var end = offset
            while (end < data.size && data[end] != 0.toByte()) end++
            val text = String(data, offset, end - offset, Charsets.UTF_8)
            offset = minOf(end + 1, data.size)
            return text.ifBlank { null }
        }
        val filename = readUtf16()
        val captureDate = readUtf16()
        return ObjectInfoData(format, size, width, height, filename, captureDate)
    }

    /** 从 LiveViewObject 数据中提取 JPEG（SOI..EOI）。 */
    fun extractJpeg(data: ByteArray): ByteArray? {
        val start = indexOf(data, 0xFF.toByte(), 0xD8.toByte(), 0)
        if (start < 0) return null
        val end = indexOf(data, 0xFF.toByte(), 0xD9.toByte(), start + 2)
        if (end < 0) return null
        return data.copyOfRange(start, end + 2)
    }

    /** GetDevicePropDesc(0x1014) 解析结果（规范 9.4）。 */
    data class PropDesc(
        val code: Int,
        val dataType: Int,
        /** 0=只读(Get) / 1=可读写(Get/Set)，见规范 9.4 GetSet 字段。 */
        val getSet: Boolean,
        val defaultValue: Long?,
        val currentValue: Long?,
        val values: List<Long>,
    )

    /**
     * 解析 GetDevicePropDesc(0x1014) 的完整数据集（规范 9.4/9.6.2）：
     * PropCode(2) + DataType(2) + GetSet(1) + Default(DTS) + Current(DTS)
     * + FormFlag(1) + [NumberOfValue(2) + SupportedValue[DTS]]。
     * 仅支持 2 字节属性码（0x1014 不支持 4 字节码）与枚举 Form；Range 等其它 Form 返回空 values。
     */
    fun parsePropDesc(data: ByteArray): PropDesc? {
        if (data.size < 10) return null
        var offset = 0
        val code = littleEndianUShort(data, offset); offset += 2
        val dataType = littleEndianUShort(data, offset); offset += 2
        val getSet = (data[offset].toInt() and 0xFF) == 1; offset += 1
        val dts = when (dataType) {
            0x0003, 0x0004 -> 2
            0x0005, 0x0006 -> 4
            else -> return null
        }
        fun readValue(off: Int): Long = when {
            // 有符号类型（INT16 0x0003 / INT32 0x0005，如曝光补偿的负值）需符号扩展
            dts == 2 && dataType == 0x0003 -> littleEndianUShort(data, off).toShort().toLong()
            dts == 2 -> littleEndianUShort(data, off).toLong()
            dataType == 0x0005 -> littleEndianInt(data, off).toLong()
            else -> littleEndianInt(data, off).toLong() and 0xFFFFFFFFL
        }
        if (offset + dts * 2 + 1 > data.size) return null
        val default = readValue(offset); offset += dts
        val current = readValue(offset); offset += dts
        val formFlag = data[offset].toInt() and 0xFF; offset += 1
        val values = ArrayList<Long>()
        if (formFlag == 2 && offset + 2 <= data.size) {
            val count = littleEndianUShort(data, offset); offset += 2
            repeat(count) {
                if (offset + dts > data.size) return PropDesc(code, dataType, getSet, default, current, values)
                values += readValue(offset)
                offset += dts
            }
        }
        return PropDesc(code, dataType, getSet, default, current, values)
    }

    /** 仅取枚举值列表（保留旧接口）。 */
    fun parsePropDescEnums(data: ByteArray): List<Long> = parsePropDesc(data)?.values ?: emptyList()

    private fun indexOf(data: ByteArray, b0: Byte, b1: Byte, from: Int): Int {
        var i = from
        while (i < data.size - 1) {
            if (data[i] == b0 && data[i + 1] == b1) return i
            i++
        }
        return -1
    }

    private fun littleEndianUShort(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun bigEndianUShort(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun bigEndianUInt(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)

    private fun littleEndianUInt(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    /** 解析 PTP 数据集用的顺序小端游标；越界返回 null。 */
    private class Cursor(private val data: ByteArray) {
        var pos = 0
        val remaining: Int get() = data.size - pos

        fun u16(): Int? {
            if (remaining < 2) return null
            val v = (data[pos].toInt() and 0xFF) or ((data[pos + 1].toInt() and 0xFF) shl 8)
            pos += 2
            return v
        }

        fun u32(): Long? {
            if (remaining < 4) return null
            var v = 0L
            for (i in 0 until 4) v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
            pos += 4
            return v
        }

        fun u64(): Long? {
            if (remaining < 8) return null
            var v = 0L
            for (i in 0 until 8) {
                v = v or ((data[pos + i].toLong() and 0xFF) shl (8 * i))
            }
            pos += 8
            return v
        }

        /** UINT32 count 后跟 count 个 UINT16（DeviceInfo 的数组字段）。 */
        fun u16Array(): List<Int>? {
            val count = u32() ?: return null
            if (count < 0 || count > 100_000L) return null
            val n = count.toInt()
            if (remaining < n * 2) return null
            val out = ArrayList<Int>(n)
            repeat(n) { out += u16() ?: return null }
            return out
        }

        /** PTP String：长度字节（含结尾 NUL 的字符数）+ UTF-16LE；长度 0 表示空串。 */
        fun ptpString(): String? {
            if (remaining < 1) return null
            val chars = data[pos++].toInt() and 0xFF
            if (chars == 0) return ""
            val bytes = chars * 2
            if (remaining < bytes) return null
            val text = String(data, pos, bytes, Charsets.UTF_16LE).trimEnd('\u0000')
            pos += bytes
            return text
        }
    }
}
