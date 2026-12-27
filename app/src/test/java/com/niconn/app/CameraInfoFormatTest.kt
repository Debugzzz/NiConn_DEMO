package com.niconn.app

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraInfoFormatTest {
    @Test
    fun `formats counts with grouping separators`() {
        assertEquals("12,345", formatCount(12345))
        assertEquals("0", formatCount(0))
        assertEquals("1,234,567", formatCount(1_234_567))
    }

    @Test
    fun `formats storage bytes`() {
        assertEquals("256 GB", formatStorageBytes(256L * 1024 * 1024 * 1024))
        assertEquals("1.5 GB", formatStorageBytes(1536L * 1024 * 1024))
        assertEquals("512 MB", formatStorageBytes(512L * 1024 * 1024))
        assertEquals("0 KB", formatStorageBytes(0))
    }

    @Test
    fun `formats hero model name`() {
        assertEquals("Z50II", formatHeroModel("Nikon Z50II"))
        assertEquals("Z50II", formatHeroModel("Z50II"))
        assertEquals("Z6III", formatHeroModel("Nikon Z6III"))
        assertEquals(null, formatHeroModel("  "))
    }

    @Test
    fun `formats firmware version`() {
        assertEquals("Ver. 1.04", formatFirmwareVersion("V1.04"))
        assertEquals("Ver. 2.01", formatFirmwareVersion("v2.01"))
        assertEquals("Ver. 2.01", formatFirmwareVersion("Ver. 2.01"))
        assertEquals("Ver. C 1.02", formatFirmwareVersion("C 1.02"))
        assertEquals(null, formatFirmwareVersion(null))
    }
}
