package com.niconn.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NikonExifReaderTest {
    @Test
    fun `reads shutter count and lens model from jpeg exif app1`() {
        val jpeg = NikonExifFixtures.buildJpeg(
            lensModel = "NIKKOR Z DX 16-50mm f/3.5-6.3 VR",
            shutter = 123456,
            mechanical = 999,
        )

        val parsed = NikonExifReader.parse(jpeg)
        assertEquals(123456L, parsed?.shutterCount)
        assertEquals("NIKKOR Z DX 16-50mm f/3.5-6.3 VR", parsed?.lensModel)
    }

    @Test
    fun `reads exif from raw nef tiff without jpeg wrapper`() {
        val tiff = NikonExifFixtures.buildTiff(
            lensModel = "NIKKOR Z 50mm f/1.8 S",
            shutter = 42,
            mechanical = null,
        )

        val parsed = NikonExifReader.parse(tiff)
        assertEquals(42L, parsed?.shutterCount)
        assertEquals("NIKKOR Z 50mm f/1.8 S", parsed?.lensModel)
    }

    @Test
    fun `falls back to mechanical shutter count when total count missing`() {
        val jpeg = NikonExifFixtures.buildJpeg(lensModel = null, shutter = null, mechanical = 777)

        val parsed = NikonExifReader.parse(jpeg)
        assertEquals(777L, parsed?.shutterCount)
        assertNull(parsed?.lensModel)
    }

    @Test
    fun `returns null for non exif data`() {
        assertNull(NikonExifReader.parse(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())))
        assertNull(NikonExifReader.parse(ByteArray(64) { 0x11 }))
    }
}
