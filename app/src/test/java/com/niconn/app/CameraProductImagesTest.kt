package com.niconn.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CameraProductImagesTest {
    @Test
    fun `maps all EXPEED 7 models to their official front image`() {
        assertEquals(R.drawable.camera_nikon_z9_front, CameraProductImages.drawableFor("Z9"))
        assertEquals(R.drawable.camera_nikon_z8_front, CameraProductImages.drawableFor("Z_8"))
        assertEquals(R.drawable.camera_nikon_zf_front, CameraProductImages.drawableFor("Zf"))
        assertEquals(R.drawable.camera_nikon_zf_front, CameraProductImages.drawableFor("Nikon Z_f"))
        assertEquals(R.drawable.camera_nikon_z6iii_front, CameraProductImages.drawableFor("Z6III"))
        assertEquals(R.drawable.camera_nikon_z6iii_front, CameraProductImages.drawableFor("Z6_3"))
        assertEquals(R.drawable.camera_nikon_z5ii_front, CameraProductImages.drawableFor("Nikon Z5II"))
        assertEquals(R.drawable.camera_nikon_z5ii_front, CameraProductImages.drawableFor("Z5_2"))
        assertEquals(R.drawable.camera_nikon_z5iic_front, CameraProductImages.drawableFor("Z5IIC"))
        assertEquals(R.drawable.camera_nikon_z5iic_front, CameraProductImages.drawableFor("Z5_2C"))
        assertEquals(R.drawable.camera_nikon_z50ii_front, CameraProductImages.drawableFor("Nikon Z50II"))
        assertEquals(R.drawable.camera_nikon_z50ii_front, CameraProductImages.drawableFor("Z50_2"))
        assertEquals(R.drawable.camera_nikon_z70_front, CameraProductImages.drawableFor("Z70"))
        assertEquals(R.drawable.camera_nikon_z70_front, CameraProductImages.drawableFor("Z_70"))
        assertEquals(R.drawable.camera_nikon_zr_front, CameraProductImages.drawableFor("ZR"))
        assertEquals(R.drawable.camera_nikon_zr_front, CameraProductImages.drawableFor("Z_R"))
    }

    @Test
    fun `unknown or older models use generic placeholder`() {
        assertNull(CameraProductImages.drawableFor("Z6II"))
        assertNull(CameraProductImages.drawableFor("Z50"))
        assertNull(CameraProductImages.drawableFor("D850"))
        assertNull(CameraProductImages.drawableFor(null))
        assertNull(CameraProductImages.drawableFor(""))
    }
}
