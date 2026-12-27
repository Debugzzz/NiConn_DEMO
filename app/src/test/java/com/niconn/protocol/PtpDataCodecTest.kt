package com.niconn.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PtpDataCodecTest {
    @Test
    fun `parses object handle array`() {
        val data = byteArrayOf(3, 0, 0, 0, 0x29, 0x1E, 0x11, 0x53, 1, 0, 0, 0, 2, 0, 0, 0)
        assertEquals(listOf(0x53111E29, 1, 2), PtpDataCodec.parseObjectHandles(data))
    }

    @Test
    fun `extracts jpeg between SOI and EOI`() {
        val data = byteArrayOf(0, 0, 0, 0, 0xFF.toByte(), 0xD8.toByte(), 1, 2, 0xFF.toByte(), 0xD9.toByte(), 9, 9)
        assertArrayEquals(
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 0xFF.toByte(), 0xD9.toByte()),
            PtpDataCodec.extractJpeg(data),
        )
    }

    @Test
    fun `returns null when no jpeg markers`() {
        assertNull(PtpDataCodec.extractJpeg(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `parses prop desc enumeration form`() {
        // ISO 0x500F: UINT16, GetSet=1, default=100, current=100, FormFlag=2, count=4
        val data = byteArrayOf(
            0x0F, 0x50, // prop code
            0x04, 0x00, // UINT16
            0x01, // GetSet
            0x64, 0x00, // default 100
            0x64, 0x00, // current 100
            0x02, // Enumeration
            0x04, 0x00, // count 4
            0x64, 0x00, // 100
            0xC8.toByte(), 0x00, // 200
            0x90.toByte(), 0x01, // 400
            0x20, 0x03, // 800
        )
        assertEquals(listOf(100L, 200L, 400L, 800L), PtpDataCodec.parsePropDescEnums(data))
    }

    @Test
    fun `parses af frame from liveview header`() {
        val data = ByteArray(60)
        data[16] = 0x06; data[17] = 0x00 // whole width 1536 (big-endian)
        data[18] = 0x04; data[19] = 0x00 // whole height 1024
        data[41] = 1 // focus driving
        data[42] = 2 // focused
        data[44] = 1 // af area number
        data[48] = 0x01; data[49] = 0x40 // hSize 320
        data[50] = 0x01; data[51] = 0x20 // vSize 288
        data[52] = 0x03; data[53] = 0x00 // hCenter 768
        data[54] = 0x02; data[55] = 0x00 // vCenter 512
        val af = PtpDataCodec.parseAfFrame(data)
        assertEquals(320, af?.hSize)
        assertEquals(288, af?.vSize)
        assertEquals(768, af?.hCenter)
        assertEquals(512, af?.vCenter)
        assertEquals(2, af?.focusResult)
    }

    @Test
    fun `parses whole and image sizes from liveview header`() {
        val data = ByteArray(40)
        data[16] = 0x06; data[17] = 0x00 // whole width 1536
        data[18] = 0x04; data[19] = 0x00 // whole height 1024
        data[28] = 0x02; data[29] = 0x80.toByte() // image width 640
        data[30] = 0x01; data[31] = 0xA8.toByte() // image height 424
        val info = PtpDataCodec.parseViewInfo(data)
        assertEquals(1536, info?.wholeWidth)
        assertEquals(1024, info?.wholeHeight)
        assertEquals(640, info?.imageWidth)
        assertEquals(424, info?.imageHeight)
    }

    @Test
    fun `parses object format from object info`() {
        val data = byteArrayOf(0, 0, 0, 0, 0x01, 0x38, 0, 0, 0x10, 0, 0, 0)
        assertEquals(0x3801, PtpDataCodec.parseObjectFormat(data))
    }

    @Test
    fun `parses object info with filename and date`() {
        val bytes = java.io.ByteArrayOutputStream()
        bytes.write(byteArrayOf(0, 0, 0, 1)) // storage
        bytes.write(byteArrayOf(0x01, 0x38)) // format JPEG (LE)
        bytes.write(byteArrayOf(0, 0)) // protection
        bytes.write(byteArrayOf(0x10, 0, 0, 0)) // size 16 (LE)
        bytes.write(byteArrayOf(0, 0)) // thumb format
        bytes.write(byteArrayOf(0, 0, 0, 0)) // thumb size
        bytes.write(byteArrayOf(0, 0, 0, 0)) // thumb w
        bytes.write(byteArrayOf(0, 0, 0, 0)) // thumb h
        bytes.write(byteArrayOf(0x80.toByte(), 2, 0, 0)) // image w 640 (LE)
        bytes.write(byteArrayOf(0xA8.toByte(), 1, 0, 0)) // image h 424 (LE)
        bytes.write(byteArrayOf(0, 0, 0, 0x18)) // bit depth
        bytes.write(byteArrayOf(0, 0, 0, 2)) // parent
        bytes.write(byteArrayOf(0, 0)) // assoc type
        bytes.write(byteArrayOf(0, 0, 0, 0)) // assoc desc (4 bytes)
        bytes.write(byteArrayOf(0, 0, 0, 0)) // seq
        bytes.write("DSC_0001.JPG".toByteArray(Charsets.UTF_16LE))
        bytes.write(byteArrayOf(0, 0))
        bytes.write("2026:08:06 12:00:00".toByteArray(Charsets.UTF_16LE))
        bytes.write(byteArrayOf(0, 0))
        val info = PtpDataCodec.parseObjectInfo(bytes.toByteArray())
        assertEquals(0x3801, info?.format)
        assertEquals(16L, info?.compressedSize)
        assertEquals(640, info?.imageWidth)
        assertEquals(424, info?.imageHeight)
        assertEquals("DSC_0001.JPG", info?.filename)
        assertEquals("2026:08:06 12:00:00", info?.captureDate)
    }

    @Test
    fun `parses object info with spec length-prefixed strings`() {
        // PTP 规范 9.2 STRING：字符数(1B，含结尾空字符) + UTF-16LE（真机格式）
        fun ptpString(text: String): ByteArray =
            byteArrayOf((text.length + 1).toByte()) +
                text.toByteArray(Charsets.UTF_16LE) + byteArrayOf(0, 0)
        val header = byteArrayOf(
            0, 0, 0, 1, // storage
            0x01, 0x38, // format JPEG (LE)
            0, 0, // protection
            0x10, 0, 0, 0, // size 16 (LE)
            0, 0, // thumb format
            0, 0, 0, 0, // thumb size
            0, 0, 0, 0, // thumb w
            0, 0, 0, 0, // thumb h
            0x80.toByte(), 2, 0, 0, // image w 640 (LE)
            0xA8.toByte(), 1, 0, 0, // image h 424 (LE)
            0, 0, 0, 0x18, // bit depth
            0, 0, 0, 2, // parent
            0, 0, // assoc type
            0, 0, 0, 0, // assoc desc
            0, 0, 0, 0, // seq
        )
        val data = header +
            ptpString("DSC_0001.JPG") +
            ptpString("20260816T121300") +
            ptpString("20260816T121301") +
            byteArrayOf(0) // keywords：空字符串
        val info = PtpDataCodec.parseObjectInfo(data)
        assertEquals("DSC_0001.JPG", info?.filename)
        assertEquals("20260816T121300", info?.captureDate)
    }

    @Test
    fun `parses spec strings with cjk filename`() {
        fun ptpString(text: String): ByteArray =
            byteArrayOf((text.length + 1).toByte()) +
                text.toByteArray(Charsets.UTF_16LE) + byteArrayOf(0, 0)
        val header = ByteArray(52)
        header[4] = 0x00; header[5] = 0x30.toByte() // format 0x3000 NEF (LE)
        val data = header + ptpString("照片_0001.NEF") + ptpString("20260816T121300")
        val info = PtpDataCodec.parseObjectInfo(data)
        assertEquals("照片_0001.NEF", info?.filename)
        assertEquals("20260816T121300", info?.captureDate)
    }

    @Test
    fun `decodes device prop values`() {
        assertEquals(100, DevicePropValueCodec.decodeUInt8(byteArrayOf(0x64)))
        assertEquals(3200, DevicePropValueCodec.decodeUInt16(byteArrayOf(0x80.toByte(), 0x0C)))
        assertEquals(1_2500L, DevicePropValueCodec.decodeUInt32(byteArrayOf(0xD4.toByte(), 0x30, 0, 0)))
        assertEquals(-333, DevicePropValueCodec.decodeInt16(byteArrayOf(0xB3.toByte(), 0xFE.toByte())))
        assertArrayEquals(
            byteArrayOf(0x64, 0x00),
            DevicePropValueCodec.encode(DevicePropValueCodec.TYPE_UINT16, 100),
        )
        assertArrayEquals(
            byteArrayOf(0x64),
            DevicePropValueCodec.encode(DevicePropValueCodec.TYPE_UINT8, 100),
        )
    }

    @Test
    fun `parses device info dataset`() {
        val info = PtpDataCodec.parseDeviceInfo(
            MockCameraServer.buildDeviceInfo(
                manufacturer = "Nikon Corporation",
                model = "Z50_2",
                version = "V1.04",
                serial = "00000000000000000000000008095684",
            ),
        )
        assertEquals("Nikon Corporation", info?.manufacturer)
        assertEquals("Z50_2", info?.model)
        assertEquals("V1.04", info?.deviceVersion)
        assertEquals("00000000000000000000000008095684", info?.serialNumber)
        assertEquals(true, info?.operationsSupported?.contains(0x1001))
        assertEquals(true, info?.devicePropertiesSupported?.contains(0xD0E0))
    }

    @Test
    fun `returns null for truncated device info`() {
        val complete = MockCameraServer.buildDeviceInfo()
        assertNull(PtpDataCodec.parseDeviceInfo(complete.copyOfRange(0, complete.size - 4)))
        assertNull(PtpDataCodec.parseDeviceInfo(byteArrayOf(0x64, 0, 0, 0)))
    }

    @Test
    fun `parses storage ids and storage info`() {
        assertEquals(
            listOf(0x00010001),
            PtpDataCodec.parseStorageIds(byteArrayOf(1, 0, 0, 0, 1, 0, 1, 0)),
        )
        val card = PtpDataCodec.parseStorageInfo(
            MockCameraServer.buildStorageInfo(
                maxCapacity = 256L * 1024 * 1024 * 1024,
                freeSpace = 128L * 1024 * 1024 * 1024,
                freeImages = 12345,
                volumeLabel = "NIKON Z50II",
            ),
        )
        assertEquals(0x0004, card?.storageType)
        assertEquals(0x0003, card?.filesystemType)
        assertEquals(0x0002, card?.accessCapability)
        assertEquals(256L * 1024 * 1024 * 1024, card?.maxCapacity)
        assertEquals(128L * 1024 * 1024 * 1024, card?.freeSpaceInBytes)
        assertEquals(12345L, card?.freeSpaceInImages)
        assertEquals("NIKON Z50II", card?.volumeLabel)
        assertEquals(false, card?.locked)
    }

    @Test
    fun `parses empty volume label and locked storage card`() {
        val card = PtpDataCodec.parseStorageInfo(
            MockCameraServer.buildStorageInfo(
                maxCapacity = 64L * 1024 * 1024 * 1024,
                freeSpace = 1024,
                freeImages = 0,
                accessCapability = 1,
                volumeLabel = "",
            ),
        )!!
        assertNull(card.volumeLabel)
        assertEquals(true, card.locked)
        assertNull(PtpDataCodec.parseStorageInfo(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `prop desc enums sign extend int16 negatives`() {
        // ExposureBiasCompensation(0x5010) INT16 枚举：0/+333/-333，负值必须符号扩展
        val bytes = byteArrayOf(
            0x10, 0x50, // prop code 0x5010 (LE)
            0x03, 0x00, // dataType INT16
            0x01, // get/set
            0x00, 0x00, // factory default 0
            0x00, 0x00, // current 0
            0x02, // form flag: enumeration
            0x03, 0x00, // count 3
            0x00, 0x00, // 0
            0x4D, 0x01, // +333
            0xB3.toByte(), 0xFE.toByte(), // -333 (0xFEB3 as INT16)
        )
        assertEquals(listOf(0L, 333L, -333L), PtpDataCodec.parsePropDescEnums(bytes))
    }

    @Test
    fun `parses full prop desc with getSet current and signed enums`() {
        // ExposureBiasCompensation(0x5010) INT16：default 0, current +5000, getSet=1
        val data = byteArrayOf(
            0x10, 0x50, // prop code
            0x03, 0x00, // INT16
            0x01, // GetSet
            0x00, 0x00, // default 0
            0x88.toByte(), 0x13, // current 5000
            0x02, // enumeration
            0x02, 0x00, // count 2
            0x4D, 0x01, // +333
            0xB3.toByte(), 0xFE.toByte(), // -333
        )
        val desc = PtpDataCodec.parsePropDesc(data)!!
        assertEquals(0x5010, desc.code)
        assertEquals(true, desc.getSet)
        assertEquals(0L, desc.defaultValue)
        assertEquals(5000L, desc.currentValue)
        assertEquals(listOf(333L, -333L), desc.values)
    }
}
