package com.niconn.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NikonNamesTest {
    @Test
    fun `formats nikon camera model codes`() {
        assertEquals("Nikon Z50II", NikonNames.formatModel("Nikon Corporation", "Z50_2"))
        assertEquals("Nikon Z6III", NikonNames.formatModel("NIKON CORPORATION", "Z6_3"))
        assertEquals("Nikon Z50II", NikonNames.formatModel(null, "Z50_2"))
        assertEquals("Nikon Z50II", NikonNames.formatModelFromSerial("Z50_2_8095684"))
        assertEquals("Nikon Z9", NikonNames.formatModel("Nikon Corporation", "Z_9"))
        assertEquals("Nikon Z70", NikonNames.formatModel("Nikon Corporation", "Z_70"))
        assertEquals("Nikon Z5IIC", NikonNames.formatModel("Nikon Corporation", "Z5_2C"))
        assertEquals("Nikon Zf", NikonNames.formatModel("Nikon Corporation", "Z_f"))
        assertEquals("Nikon ZR", NikonNames.formatModel("Nikon Corporation", "Z_R"))
        assertEquals("SONY ILCE-7CM2", NikonNames.formatModel("SONY CORPORATION", "ILCE-7CM2"))
        assertEquals("Canon EOS R5", NikonNames.formatModel("Canon Inc.", "EOS R5"))
        assertNull(NikonNames.formatModel(null, null))
    }

    @Test
    fun `trims zero padded numeric serial numbers`() {
        assertEquals("8095684", NikonNames.formatSerial("00000000000000000000000008095684"))
        assertEquals("ABC123", NikonNames.formatSerial("ABC123"))
        assertNull(NikonNames.formatSerial(null))
    }

    @Test
    fun `maps z lens ids to model names`() {
        assertEquals("NIKKOR Z DX 16-50mm f/3.5-6.3 VR", NikonNames.lensName(11))
        assertEquals("NIKKOR Z 50mm f/1.8 S", NikonNames.lensName(9))
        assertEquals("NIKKOR Z 600mm f/4 TC VR S + TC-1.4x", NikonNames.lensName(32769))
        assertNull(NikonNames.lensName(9999))
    }
}
