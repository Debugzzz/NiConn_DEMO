package com.niconn.service

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NefPreviewLocatorTest {
    private fun jpeg(size: Int): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte()) +
            ByteArray(size - 4) { 0x33 } +
            byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    private fun putLe16(buf: ByteArray, off: Int, value: Int) {
        buf[off] = (value and 0xFF).toByte()
        buf[off + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun putLe32(buf: ByteArray, off: Int, value: Int) {
        buf[off] = (value and 0xFF).toByte()
        buf[off + 1] = ((value shr 8) and 0xFF).toByte()
        buf[off + 2] = ((value shr 16) and 0xFF).toByte()
        buf[off + 3] = ((value shr 24) and 0xFF).toByte()
    }

    @Test
    fun `locates preview via ifd0 jpeg tags with partial reads`() = runBlocking {
        val preview = jpeg(1500)
        val previewOffset = 70_000
        val file = ByteArray(previewOffset + preview.size + 8)
        file[0] = 'I'.code.toByte(); file[1] = 'I'.code.toByte()
        putLe16(file, 2, 42)
        putLe32(file, 4, 8)
        putLe16(file, 8, 2)
        putLe16(file, 10, 0x0201); putLe16(file, 12, 4); putLe32(file, 14, 1); putLe32(file, 18, previewOffset)
        putLe16(file, 22, 0x0202); putLe16(file, 24, 4); putLe32(file, 26, 1); putLe32(file, 30, preview.size)
        putLe32(file, 34, 0)
        System.arraycopy(preview, 0, file, previewOffset, preview.size)

        var totalRequested = 0L
        val found = NefPreviewLocator.findPreview(file.size.toLong()) { offset, length ->
            totalRequested += length
            val end = minOf(offset + length, file.size.toLong()).toInt()
            if (offset >= file.size) null else file.copyOfRange(offset.toInt(), end)
        }
        assertEquals(PreviewRange(previewOffset.toLong(), preview.size.toLong()), found)
        // 只读了头/IFD/校验字节和预览本身，没有拉取整文件
        assertEquals(true, totalRequested < file.size)
    }

    @Test
    fun `locates preview nested in subifd and picks the largest`() = runBlocking {
        val small = jpeg(120)
        val large = jpeg(2048)
        val smallOffset = 64 * 1024
        val largeOffset = 80 * 1024
        val file = ByteArray(largeOffset + large.size + 8)
        file[0] = 'I'.code.toByte(); file[1] = 'I'.code.toByte()
        putLe16(file, 2, 42)
        putLe32(file, 4, 8)
        // IFD0: SubIFD(0x014A) -> offset 100
        putLe16(file, 8, 1)
        putLe16(file, 10, 0x014A); putLe16(file, 12, 4); putLe32(file, 14, 1); putLe32(file, 18, 100)
        putLe32(file, 22, 0)
        // SubIFD at 100: two previews via next IFD
        putLe16(file, 100, 2)
        putLe16(file, 102, 0x0201); putLe16(file, 104, 4); putLe32(file, 106, 1); putLe32(file, 110, smallOffset)
        putLe16(file, 114, 0x0202); putLe16(file, 116, 4); putLe32(file, 118, 1); putLe32(file, 122, small.size)
        putLe32(file, 126, 200)
        // next IFD at 200: large preview
        putLe16(file, 200, 2)
        putLe16(file, 202, 0x0201); putLe16(file, 204, 4); putLe32(file, 206, 1); putLe32(file, 210, largeOffset)
        putLe16(file, 214, 0x0202); putLe16(file, 216, 4); putLe32(file, 218, 1); putLe32(file, 222, large.size)
        putLe32(file, 226, 0)
        System.arraycopy(small, 0, file, smallOffset, small.size)
        System.arraycopy(large, 0, file, largeOffset, large.size)

        val found = NefPreviewLocator.findPreview(file.size.toLong()) { offset, length ->
            val end = minOf(offset + length, file.size.toLong()).toInt()
            if (offset >= file.size) null else file.copyOfRange(offset.toInt(), end)
        }
        assertEquals(PreviewRange(largeOffset.toLong(), large.size.toLong()), found)
    }

    @Test
    fun `locates preview in nikon makernote nested tiff`() = runBlocking {
        val preview = jpeg(1800)
        val makerBase = 64
        val tiffBase = makerBase + 10
        val ifdRel = 8
        val previewRel = 128
        val total = tiffBase + previewRel + preview.size + 8
        val file = ByteArray(total)
        file[0] = 'I'.code.toByte(); file[1] = 'I'.code.toByte()
        putLe16(file, 2, 42)
        putLe32(file, 4, 8)
        // IFD0: MakerNote 0x927C, UNDEFINED, count enough, offset makerBase
        putLe16(file, 8, 1)
        putLe16(file, 10, 0x927C); putLe16(file, 12, 7); putLe32(file, 14, 200); putLe32(file, 18, makerBase)
        putLe32(file, 22, 0)
        // MakerNote: Nikon header 10 bytes, then nested TIFF at tiffBase
        "Nikon".toByteArray().copyInto(file, makerBase)
        file[makerBase + 6] = 2
        file[tiffBase] = 'I'.code.toByte(); file[tiffBase + 1] = 'I'.code.toByte()
        putLe16(file, tiffBase + 2, 42)
        putLe32(file, tiffBase + 4, ifdRel)
        val ifd = tiffBase + ifdRel
        putLe16(file, ifd, 2)
        putLe16(file, ifd + 2, 0x0201); putLe16(file, ifd + 4, 4); putLe32(file, ifd + 6, 1); putLe32(file, ifd + 10, previewRel)
        putLe16(file, ifd + 14, 0x0202); putLe16(file, ifd + 16, 4); putLe32(file, ifd + 18, 1); putLe32(file, ifd + 22, preview.size)
        putLe32(file, ifd + 26, 0)
        System.arraycopy(preview, 0, file, tiffBase + previewRel, preview.size)

        val found = NefPreviewLocator.findPreview(file.size.toLong()) { offset, length ->
            val end = minOf(offset + length, file.size.toLong()).toInt()
            if (offset >= file.size) null else file.copyOfRange(offset.toInt(), end)
        }
        assertEquals(PreviewRange((tiffBase + previewRel).toLong(), preview.size.toLong()), found)
    }

    @Test
    fun `returns null for non-tiff data`() = runBlocking {
        val file = ByteArray(64) { 0x11 }
        val found = NefPreviewLocator.findPreview(file.size.toLong()) { offset, length ->
            if (offset >= file.size) null else file.copyOfRange(offset.toInt(), minOf(offset + length, file.size.toLong()).toInt())
        }
        assertNull(found)
    }
}

class EmbeddedJpegFileTest {
    @Test
    fun `extracts largest embedded jpeg from file without loading whole file`() {
        val tmp = java.io.File.createTempFile("nef-test", ".bin")
        try {
            val small = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(20) { 1 } + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
            val large = byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + ByteArray(5000) { 2 } + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
            tmp.outputStream().use { out ->
                out.write(ByteArray(70000) { 0 })
                out.write(small)
                out.write(ByteArray(300) { 0 })
                out.write(large)
                out.write(ByteArray(100) { 0 })
            }
            val found = extractLargestEmbeddedJpegFromFile(tmp)
            org.junit.Assert.assertArrayEquals(large, found)
        } finally {
            tmp.delete()
        }
    }
}
