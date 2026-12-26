package com.niconn.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ShutterFormatTest {
    @Test
    fun `maps grouped exposure time values to camera-standard shutter labels`() {
        assertEquals("1/320s", formatShutterValue(31))
        assertEquals("1/160s", formatShutterValue(62))
        assertEquals("1/250s", formatShutterValue(40))
        assertEquals("1/60s", formatShutterValue(166))
        assertEquals("1/6s", formatShutterValue(1666))
        assertEquals("1/3s", formatShutterValue(3333))
        assertEquals("1/2.5s", formatShutterValue(4000))
        assertEquals("1/2s", formatShutterValue(5000))
        assertEquals("1/1.6s", formatShutterValue(6250))
        assertEquals("1/1.3s", formatShutterValue(7692))
    }

    @Test
    fun `maps top shutter speed according to camera support`() {
        assertEquals("1/4000s", formatShutterValue(2))
        assertEquals("1/8000s", formatShutterValue(1, supportsUltraFast = true))
        assertEquals("1/5000s", formatShutterValue(2, supportsUltraFast = true))
    }

    @Test
    fun `formats seconds bulb time and null`() {
        assertEquals("1s", formatShutterValue(10000))
        assertEquals("1.3s", formatShutterValue(13000))
        assertEquals("2s", formatShutterValue(20000))
        assertEquals("2.5s", formatShutterValue(25000))
        assertEquals("30s", formatShutterValue(300000))
        assertEquals("Bulb", formatShutterValue(0xFFFFFFFFL))
        assertEquals("Time", formatShutterValue(0xFFFFFFFDL))
        assertEquals("--", formatShutterValue(null))
    }
}
