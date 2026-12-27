package com.niconn.service

import com.niconn.protocol.ConnectionMode
import com.niconn.protocol.MockCameraServer
import com.niconn.protocol.MockObject
import com.niconn.protocol.PtpIpSession
import com.niconn.protocol.generateClientUuid
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraInfoControllerTest {
    @Test
    fun `reads battery storage and lens from property commands`() = withServer { session ->
        val controller = CameraInfoController(session)
        assertEquals(100, controller.readBatteryPercent())

        val cards = controller.readStorageCards()
        assertEquals(1, cards?.size)
        val card = cards!!.first()
        assertEquals(0x00010001, card.storageId)
        assertEquals("NIKON Z50II", card.volumeLabel)
        assertEquals(256L * 1024 * 1024 * 1024, card.maxCapacityBytes)
        assertEquals(128L * 1024 * 1024 * 1024, card.freeSpaceBytes)
        assertEquals(1428L, card.photoCount)
        assertEquals(128L * 1024 * 1024 * 1024, card.usedBytes)
        assertEquals(false, card.locked)

        val lens = controller.readLens()
        assertEquals(true, lens.mounted)
        assertEquals(11, lens.lensId)
        assertEquals("NIKKOR Z DX 16-50mm f/3.5-6.3 VR", lens.model)
    }

    @Test
    fun `falls back to counting image handles when GetNumObjects unsupported`() = withServer(
        MockCameraServer(allowGetNumObjects = false),
    ) { session ->
        // 默认 3 个对象：JPEG、NEF、JPEG，按格式过滤去重后应为 3 张
        val card = CameraInfoController(session).readStorageCards()!!.first()
        assertEquals(3L, card.photoCount)
    }

    @Test
    fun `handles low battery and empty storage slots`() = withServer(
        MockCameraServer(batteryPercent = 35, storageIds = emptyList()),
    ) { session ->
        val controller = CameraInfoController(session)
        assertEquals(35, controller.readBatteryPercent())
        assertEquals(emptyList<StorageCardInfo>(), controller.readStorageCards())
    }

    @Test
    fun `falls back to standard storage ids when vendor query unsupported`() = withServer(
        MockCameraServer(allowVendorStorageIds = false),
    ) { session ->
        val cards = CameraInfoController(session).readStorageCards()
        assertEquals(1, cards?.size)
        assertEquals(0x00010001, cards?.first()?.storageId)
    }

    @Test
    fun `ignores placeholder storage id when card is absent`() = withServer(
        MockCameraServer(storageIds = listOf(0x00010000)),
    ) { session ->
        val controller = CameraInfoController(session)
        assertEquals(emptyList<StorageCardInfo>(), controller.readStorageCards())
    }

    @Test
    fun `reports lens not mounted`() = withServer(
        MockCameraServer(lensSort = 0, lensId = 0),
    ) { session ->
        val lens = CameraInfoController(session).readLens()
        assertEquals(false, lens.mounted)
        assertNull(lens.model)
        assertNull(lens.lensId)
    }

    @Test
    fun `reads shutter count and lens from latest photo exif`() = withServer(
        MockCameraServer(
            objects = listOf(MockObject(7, 0x3801)),
            objectBytes = mapOf(
                7 to NikonExifFixtures.buildJpeg(
                    lensModel = "NIKKOR Z 50mm f/1.8 S",
                    shutter = 54321,
                ),
            ),
        ),
    ) { session ->
        val parsed = CameraInfoController(session).readLatestImageExif()
        assertEquals(54321L, parsed?.shutterCount)
        assertEquals("NIKKOR Z 50mm f/1.8 S", parsed?.lensModel)
    }

    @Test
    fun `latest photo exif is null when camera has no photos`() = withServer(
        MockCameraServer(objects = emptyList()),
    ) { session ->
        assertNull(CameraInfoController(session).readLatestImageExif())
    }

    @Test
    fun `falls back to legacy partial object read when extended read unsupported`() = withServer(
        MockCameraServer(
            objects = listOf(MockObject(3, 0x3000)),
            objectBytes = mapOf(
                3 to NikonExifFixtures.buildTiff(
                    lensModel = "NIKKOR Z 24-70mm f/4 S",
                    shutter = 8888,
                ),
            ),
            allowPartialObjectEx = false,
        ),
    ) { session ->
        val parsed = CameraInfoController(session).readLatestImageExif()
        assertTrue(parsed != null)
        assertEquals(8888L, parsed?.shutterCount)
        assertEquals("NIKKOR Z 24-70mm f/4 S", parsed?.lensModel)
    }

    private fun withServer(
        server: MockCameraServer = MockCameraServer(),
        block: suspend (PtpIpSession) -> Unit,
    ) = runBlocking {
        server.use { s ->
            val session = PtpIpSession()
            try {
                val info = session.connect(
                    host = "127.0.0.1",
                    port = s.port,
                    uuid = generateClientUuid(ConnectionMode.COMPUTER),
                    clientName = "Test",
                    mode = ConnectionMode.COMPUTER,
                    pairingPhase = false,
                )
                session.attachSession(info.sessionId)
                block(session)
            } finally {
                session.close()
            }
        }
    }
}
