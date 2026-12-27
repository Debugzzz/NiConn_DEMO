package com.niconn.service

import com.niconn.protocol.ConnectionMode
import com.niconn.protocol.MockCameraServer
import com.niconn.protocol.NkOps
import com.niconn.protocol.PtpIpSession
import com.niconn.protocol.generateClientUuid
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File

class GalleryPerformanceTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private suspend fun connect(server: MockCameraServer): PtpIpSession {
        val session = PtpIpSession()
        val info = session.connect(
            host = "127.0.0.1",
            port = server.port,
            uuid = generateClientUuid(ConnectionMode.COMPUTER),
            clientName = "Test",
            mode = ConnectionMode.COMPUTER,
            pairingPhase = false,
        )
        session.attachSession(info.sessionId)
        return session
    }

    @Test
    fun `fhd picture returns camera jpeg or null when unsupported`() = runBlocking {
        val fhd = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 0xFF.toByte(), 0xD9.toByte())
        MockCameraServer(fhdBytes = fhd).use { server ->
            val session = connect(server)
            assertArrayEquals(fhd, GalleryController(session).loadFhdPicture(1))
            session.close()
        }
        MockCameraServer(fhdBytes = null).use { server ->
            val session = connect(server)
            assertNull(GalleryController(session).loadFhdPicture(1))
            session.close()
        }
    }

    @Test
    fun `partial object range reads exact slice across chunks`() = runBlocking {
        val data = ByteArray(100_000) { (it * 31).toByte() }
        MockCameraServer(objectBytes = mapOf(1 to data)).use { server ->
            val session = connect(server)
            val controller = GalleryController(session)
            val slice = controller.loadRange(1, offset = 1234, size = 70_000, maxChunk = 4096)
            assertArrayEquals(data.copyOfRange(1234, 1234 + 70_000), slice)
            session.close()
        }
    }

    @Test
    fun `embedded preview is located by tiff ifd and fetched via partial reads`() = runBlocking {
        val preview = syntheticJpeg(1500)
        val previewOffset = 70_000 // beyond 64KB probe, forces partial reads
        val nef = tiffWithJpegPreview(preview, previewOffset)
        MockCameraServer(objectBytes = mapOf(2 to nef)).use { server ->
            val session = connect(server)
            val controller = GalleryController(session)
            val found = controller.loadEmbeddedPreview(2, nef.size.toLong())
            assertArrayEquals(preview, found)
            session.close()
        }
    }

    @Test
    fun `download uses high speed for large objects and streams exact bytes`() = runBlocking {
        val data = ByteArray(300_000) { (it * 7 + 3).toByte() }
        MockCameraServer(objectBytes = mapOf(2 to data)).use { server ->
            val session = connect(server)
            val controller = GalleryController(session, highSpeedThreshold = 1)
            val out = File(tmp.root, "hs.nef")
            assertEquals(DownloadOutcome.SUCCESS, controller.downloadImageToFile(2, out))
            assertArrayEquals(data, out.readBytes())
            session.close()
        }
    }

    @Test
    fun `download falls back to streamed getObject when high speed unsupported`() = runBlocking {
        val data = ByteArray(300_000) { (it * 13 + 5).toByte() }
        MockCameraServer(objectBytes = mapOf(2 to data), allowHighSpeed = false).use { server ->
            val session = connect(server)
            val controller = GalleryController(session, highSpeedThreshold = 1)
            val out = File(tmp.root, "fallback.nef")
            assertEquals(DownloadOutcome.SUCCESS, controller.downloadImageToFile(2, out))
            assertArrayEquals(data, out.readBytes())
            session.close()
        }
    }

    @Test
    fun `streaming getObject does not leave data in response and reports bytes written`() = runBlocking {
        val data = ByteArray(200_000) { (it * 17 + 9).toByte() }
        MockCameraServer(objectBytes = mapOf(1 to data)).use { server ->
            val session = connect(server)
            val sink = ByteArrayOutputStream()
            val result = session.sendCommandToStream(NkOps.GetObject, listOf(1), sink)
            assertEquals(NkOps.OK, result.response.code)
            assertEquals(data.size.toLong(), result.bytesWritten)
            assertEquals(0, result.response.data.size)
            assertArrayEquals(data, sink.toByteArray())
            session.close()
        }
    }

    @Test
    fun `cancelling high speed download terminates transfer and keeps session usable`() = runBlocking {
        val data = ByteArray(10_000) { (it * 3 + 1).toByte() }
        MockCameraServer(objectBytes = mapOf(1 to data)).use { server ->
            val session = connect(server)
            val sink = ByteArrayOutputStream()
            var cancel = false
            val result = session.downloadHighSpeed(
                handle = 1,
                totalSize = data.size.toLong(),
                sink = sink,
                chunkSize = 1024,
                onProgress = { done, _ -> if (done >= 1024) cancel = true },
                isCancelled = { cancel },
            )
            assertTrue(result is com.niconn.protocol.HighSpeedDownload.Cancelled)
            assertEquals(1024L, (result as com.niconn.protocol.HighSpeedDownload.Cancelled).bytesWritten)
            assertEquals(1024, sink.size())
            // 取消后会话仍然可用（HighSpeed 已终止、application mode 已关闭）
            assertArrayEquals(MockCameraServer.MOCK_JPEG, GalleryController(session).loadFhdPicture(1))
            session.close()
        }
    }

    @Test
    fun `cancelling cached fallback stream drains remaining data and returns cancelled`() = runBlocking {
        val data = ByteArray(200_000) { (it * 17 + 9).toByte() }
        MockCameraServer(objectBytes = mapOf(1 to data), allowHighSpeed = false).use { server ->
            val session = connect(server)
            val sink = ByteArrayOutputStream()
            var cancel = false
            val result = session.sendCommandToStream(
                opcode = NkOps.GetObject,
                params = listOf(1),
                sink = sink,
                onProgress = { _ -> cancel = true },
                shouldCancel = { cancel },
            )
            assertTrue(result.cancelled)
            assertTrue(result.bytesWritten < data.size)
            // 数据帧已排空，下一条命令可正常响应
            assertArrayEquals(MockCameraServer.MOCK_JPEG, GalleryController(session).loadFhdPicture(1))
            session.close()
        }
    }

    @Test
    fun `controller returns cancelled outcome without fallback when cancelled`() = runBlocking {
        val data = ByteArray(300_000) { 1 }
        MockCameraServer(objectBytes = mapOf(2 to data), allowHighSpeed = false).use { server ->
            val session = connect(server)
            val controller = GalleryController(session, highSpeedThreshold = 1)
            val out = File(tmp.root, "cancelled.nef")
            var cancel = false
            val outcome = controller.downloadImageToFile(
                handle = 2,
                file = out,
                onProgress = { done, _ -> if (done >= 4096) cancel = true },
                isCancelled = { cancel },
            )
            assertEquals(DownloadOutcome.CANCELLED, outcome)
            assertTrue(!out.exists() || out.length() == 0L)
            session.close()
        }
    }

    @Test
    fun `high speed download splits into requested chunks`() = runBlocking {
        val data = ByteArray(10_000) { (it * 5 + 1).toByte() }
        MockCameraServer(objectBytes = mapOf(1 to data)).use { server ->
            val session = connect(server)
            val sink = ByteArrayOutputStream()
            val progress = ArrayList<Long>()
            val result = session.downloadHighSpeed(
                handle = 1,
                totalSize = data.size.toLong(),
                sink = sink,
                chunkSize = 1024,
                onProgress = { done, _ -> progress += done },
            )
            assertTrue(result is com.niconn.protocol.HighSpeedDownload.Success)
            assertEquals(data.size.toLong(), (result as com.niconn.protocol.HighSpeedDownload.Success).bytesWritten)
            assertArrayEquals(data, sink.toByteArray())
            assertEquals(10, progress.size)
            assertEquals(10_000L, progress.last())
            session.close()
        }
    }

    private fun syntheticJpeg(size: Int): ByteArray =
        byteArrayOf(0xFF.toByte(), 0xD8.toByte()) +
            ByteArray(size - 4) { (it * 3).toByte() } +
            byteArrayOf(0xFF.toByte(), 0xD9.toByte())

    /** Minimal little-endian TIFF/NEF: IFD0 with JPEGInterchangeFormat/Length tags. */
    private fun tiffWithJpegPreview(preview: ByteArray, previewOffset: Int): ByteArray {
        val total = previewOffset + preview.size + 16
        val out = ByteArray(total)
        out[0] = 'I'.code.toByte(); out[1] = 'I'.code.toByte()
        putLe16(out, 2, 42)
        putLe32(out, 4, 8) // IFD0 offset
        putLe16(out, 8, 2) // entry count
        // entry 0: tag 0x0201, type LONG(4), count 1, value previewOffset
        putLe16(out, 10, 0x0201)
        putLe16(out, 12, 4)
        putLe32(out, 14, 1)
        putLe32(out, 18, previewOffset)
        // entry 1: tag 0x0202, type LONG(4), count 1, value length
        putLe16(out, 22, 0x0202)
        putLe16(out, 24, 4)
        putLe32(out, 26, 1)
        putLe32(out, 30, preview.size)
        putLe32(out, 34, 0) // next IFD
        System.arraycopy(preview, 0, out, previewOffset, preview.size)
        return out
    }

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
}
