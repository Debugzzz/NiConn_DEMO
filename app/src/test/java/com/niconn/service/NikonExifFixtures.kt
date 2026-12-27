package com.niconn.service

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 测试用最小 Nikon EXIF 构造器：JPEG APP1 与 NEF/TIFF 两种容器。 */
internal object NikonExifFixtures {
    fun buildJpeg(lensModel: String?, shutter: Long?, mechanical: Long? = null): ByteArray {
        val tiff = buildTiff(lensModel, shutter, mechanical)
        val app0Payload = byteArrayOf(0x4A, 0x46, 0x49, 0x46, 0, 1, 1, 0, 0, 1, 0, 1, 0, 0)
        val app0Len = 2 + app0Payload.size
        val exifPayload = "Exif\u0000\u0000".toByteArray(Charsets.US_ASCII) + tiff
        val app1Len = 2 + exifPayload.size
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        out.write(byteArrayOf(0xFF.toByte(), 0xE0.toByte(), (app0Len shr 8).toByte(), app0Len.toByte()))
        out.write(app0Payload)
        out.write(byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (app1Len shr 8).toByte(), app1Len.toByte()))
        out.write(exifPayload)
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        return out.toByteArray()
    }

    fun buildTiff(lensModel: String?, shutter: Long?, mechanical: Long? = null): ByteArray {
        val maker = buildMakerNote(shutter, mechanical)
        val lensBytes = lensModel?.toByteArray(Charsets.US_ASCII)?.plus(0)
        val exifCount = 1 + if (lensBytes != null) 1 else 0
        val makerOffset = 26 + 2 + exifCount * 12 + 4
        val lensOffset = makerOffset + maker.size
        val total = lensOffset + (lensBytes?.size ?: 0)
        val out = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        out.put(0x49).put(0x49).putShort(42).putInt(8)
        // IFD0 @ 8：ExifIFD 指针
        out.putShort(1)
        out.putShort(0x8769.toShort()).putShort(4).putInt(1).putInt(26)
        out.putInt(0)
        // Exif IFD @ 26：MakerNote + LensModel
        out.putShort(exifCount.toShort())
        out.putShort(0x927C.toShort()).putShort(7).putInt(maker.size).putInt(makerOffset)
        if (lensBytes != null) {
            out.putShort(0xA434.toShort()).putShort(2).putInt(lensBytes.size).putInt(lensOffset)
        }
        out.putInt(0)
        out.put(maker)
        if (lensBytes != null) out.put(lensBytes)
        return out.array()
    }

    private fun buildMakerNote(shutter: Long?, mechanical: Long?): ByteArray {
        val entries = listOfNotNull(
            shutter?.let { 0x00A7 to it },
            mechanical?.let { 0x0037 to it },
        )
        val innerSize = 8 + 2 + entries.size * 12 + 4
        val out = ByteBuffer.allocate(10 + innerSize).order(ByteOrder.LITTLE_ENDIAN)
        out.put("Nikon".toByteArray(Charsets.US_ASCII))
        out.put(0)
        out.put(byteArrayOf(0x02, 0x10, 0x00, 0x00))
        // 内嵌 TIFF 头（相对自身起点寻址）
        out.put(0x49).put(0x49).putShort(42).putInt(8)
        out.putShort(entries.size.toShort())
        entries.forEach { (tag, value) ->
            out.putShort(tag.toShort()).putShort(4).putInt(1).putInt(value.toInt())
        }
        out.putInt(0)
        return out.array()
    }
}
