package com.niconn.protocol

import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class CameraHandshake(val sessionId: Int, val clientName: String)

/** 模拟机内对象：句柄 + ObjectFormatCode（0x3801 JPEG / 0x3000 NEF 等）。 */
data class MockObject(val handle: Int, val format: Int)

class MockCameraServer(
    private val listenPort: Int = 0,
    private val objects: List<MockObject> = listOf(
        MockObject(1, 0x3801),
        MockObject(2, 0x3000),
        MockObject(3, 0x3801),
    ),
    /** 覆盖指定句柄的对象内容；未覆盖时使用 [MOCK_JPEG]。 */
    private val objectBytes: Map<Int, ByteArray> = emptyMap(),
    /** GetFhdPicture 返回内容；null 表示相机回 No_FullHD_Present。 */
    private val fhdBytes: ByteArray? = MOCK_JPEG,
    /** 是否允许 ChangeApplicationMode / GetPartialObjectHighSpeed。 */
    private val allowHighSpeed: Boolean = true,
    /** 是否允许 GetPartialObjectEx；false 时回 0x200A 以测试旧 GetPartialObject 回退。 */
    private val allowPartialObjectEx: Boolean = true,
    /** 是否允许 GetVendorStorageIDs；false 时测试回退标准 GetStorageIDs。 */
    private val allowVendorStorageIds: Boolean = true,
    /** 相机可用的 StorageID 列表（空列表模拟未插卡，0x00010000 为占位）。 */
    private val storageIds: List<Int> = listOf(0x00010001),
    private val storageInfo: ByteArray = MOCK_STORAGE_INFO,
    private val batteryPercent: Int = 100,
    private val lensSort: Int = 1,
    private val lensId: Int = 11,
    private val photoCount: Long = 1428,
    /** 是否允许 GetNumObjects；false 时回 0x200A 以测试句柄计数回退。 */
    private val allowGetNumObjects: Boolean = true,
) : AutoCloseable {
    // 显式绑定 IPv4 回环：macOS 上 wildcard ServerSocket(0) 偶发 accept 收不到 127.0.0.1 连接。
    private val server = ServerSocket(listenPort, 50, InetAddress.getByName("127.0.0.1"))
    private val executor = Executors.newCachedThreadPool()
    private val handshakes = java.util.concurrent.ConcurrentLinkedQueue<CameraHandshake>()
    private val clientSockets = java.util.concurrent.ConcurrentLinkedQueue<Socket>()
    private val acceptStarted = java.util.concurrent.CountDownLatch(1)
    private val acceptThread = Thread({
        acceptStarted.countDown()
        while (!server.isClosed) {
            try {
                val socket = server.accept()
                clientSockets += socket
                executor.submit {
                    try {
                        handle(socket)
                    } catch (e: Throwable) {
                        if (!server.isClosed) {
                            System.err.println("MockCameraServer handler failed: $e")
                            e.printStackTrace()
                        }
                    }
                }
            } catch (e: Exception) {
                if (!server.isClosed) {
                    System.err.println("MockCameraServer accept loop failed: $e")
                    e.printStackTrace()
                }
                break
            }
        }
    }, "MockCameraServer-accept-${server.localPort}").apply {
        isDaemon = true
        start()
    }

    val port: Int
        get() = server.localPort

    init {
        // 确保 accept 线程就绪后再把端口交给测试。
        acceptStarted.await(2, TimeUnit.SECONDS)
    }

    fun awaitConnection(timeoutMs: Long): CameraHandshake {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            handshakes.poll()?.let { return it }
            Thread.sleep(20)
        }
        error("no connection within ${timeoutMs}ms")
    }

    private fun bytesFor(handle: Int): ByteArray =
        objectBytes[handle] ?: MOCK_JPEG

    private fun handle(socket: Socket) {
        socket.use { s ->
            val input = s.getInputStream()
            var clientName = ""
            var appMode = false
            var highSpeedHandle = -1
            var highSpeedOffset = 0L
            while (true) {
                val frame = readFrame(input) ?: return
                when (frame.packetType) {
                    1 -> {
                        clientName = decodeClientName(frame.payload)
                        handshakes += CameraHandshake(
                            sessionId = 1,
                            clientName = clientName,
                        )
                        writeFrame(
                            s,
                            PtpIpCodec.encodeFrame(
                                2,
                                byteArrayOf(1, 0, 0, 0) +
                                    "04b004550000100180013cbee158f492".hexToByteArray() +
                                    "Z50_2_8095684".toByteArray(Charsets.UTF_16LE) +
                                    byteArrayOf(0, 0, 0, 0, 1, 0),
                            ),
                        )
                    }
                    3 -> writeFrame(s, PtpIpCodec.encodeFrame(4, byteArrayOf()))
                    6 -> {
                        val request = NkCommandCodec.decodeRequest(frame.payload)
                        var responseCode = NkOps.OK
                        var responseParams: List<Long> = emptyList()

                        // 任何会重置 HighSpeed 虚拟文件指针的普通命令（对齐规范 6.2.3.5）
                        if (request.opcode !in setOf(
                                NkOps.ChangeApplicationMode,
                                NkOps.GetPartialObjectHighSpeed,
                                NkOps.GetLiveViewImageEx,
                                NkOps.GetEventEx,
                            )
                        ) {
                            highSpeedHandle = -1
                            highSpeedOffset = 0L
                        }

                        when (request.opcode) {
                            NkOps.ChangeApplicationMode -> {
                                if (!allowHighSpeed) {
                                    responseCode = 0x2002
                                } else {
                                    appMode = request.params.firstOrNull() == 1
                                }
                            }
                            NkOps.GetPartialObjectHighSpeed -> {
                                val handle = request.params.getOrNull(0) ?: 0
                                val maxSize = (request.params.getOrNull(1) ?: 0).toLong() and 0xFFFFFFFFL
                                val terminate = request.params.getOrNull(2) ?: 0
                                if (!allowHighSpeed || !appMode) {
                                    responseCode = 0x2002
                                } else if (terminate == 1) {
                                    val offsetBefore = highSpeedOffset
                                    highSpeedHandle = -1
                                    highSpeedOffset = 0L
                                    responseParams = listOf(0L, offsetBefore and 0xFFFFFFFFL, (offsetBefore ushr 32) and 0xFFFFFFFFL)
                                } else {
                                    if (highSpeedHandle != handle) {
                                        highSpeedHandle = handle
                                        highSpeedOffset = 0L
                                    }
                                    val bytes = bytesFor(handle)
                                    val offsetBefore = highSpeedOffset
                                    if (highSpeedOffset >= bytes.size) {
                                        responseParams = listOf(0L, offsetBefore and 0xFFFFFFFFL, (offsetBefore ushr 32) and 0xFFFFFFFFL)
                                    } else {
                                        val take = minOf(maxSize, (bytes.size - highSpeedOffset)).toInt()
                                        val chunk = bytes.copyOfRange(
                                            highSpeedOffset.toInt(),
                                            highSpeedOffset.toInt() + take,
                                        )
                                        writeData(s, chunk)
                                        highSpeedOffset += take
                                        responseParams = listOf(take.toLong(), offsetBefore and 0xFFFFFFFFL, (offsetBefore ushr 32) and 0xFFFFFFFFL)
                                    }
                                }
                            }
                            NkOps.GetPartialObjectEx -> {
                                if (!allowPartialObjectEx) {
                                    responseCode = NkOps.DEVICE_PROP_NOT_SUPPORTED
                                } else {
                                    val handle = request.params.getOrNull(0) ?: 0
                                    val offset = u32(request.params.getOrNull(1) ?: 0) +
                                        (u32(request.params.getOrNull(2) ?: 0) shl 32)
                                    val maxSize = u32(request.params.getOrNull(3) ?: 0) +
                                        (u32(request.params.getOrNull(4) ?: 0) shl 32)
                                    val bytes = bytesFor(handle)
                                    if (offset >= bytes.size) {
                                        responseParams = listOf(0L, 0L)
                                    } else {
                                        val take = minOf(maxSize, (bytes.size - offset)).toInt()
                                        val slice = bytes.copyOfRange(offset.toInt(), offset.toInt() + take)
                                        writeData(s, slice)
                                        responseParams = listOf(take.toLong(), 0L)
                                    }
                                }
                            }
                            NkOps.GetPartialObject -> {
                                val handle = request.params.getOrNull(0) ?: 0
                                val offset = u32(request.params.getOrNull(1) ?: 0)
                                val maxSize = u32(request.params.getOrNull(2) ?: 0)
                                val bytes = bytesFor(handle)
                                if (offset >= bytes.size) {
                                    responseParams = listOf(0L)
                                } else {
                                    val take = minOf(maxSize, (bytes.size - offset)).toInt()
                                    val slice = bytes.copyOfRange(offset.toInt(), offset.toInt() + take)
                                    writeData(s, slice)
                                    responseParams = listOf(take.toLong())
                                }
                            }
                            NkOps.GetNumObjects -> {
                                if (allowGetNumObjects) {
                                    responseParams = listOf(photoCount)
                                } else {
                                    responseCode = NkOps.DEVICE_PROP_NOT_SUPPORTED
                                }
                            }
                            NkOps.GetDeviceInfo -> {
                                writeData(s, MOCK_DEVICE_INFO)
                            }
                            NkOps.GetVendorStorageIDs -> {
                                if (allowVendorStorageIds) {
                                    writeData(s, encodeIntArray(storageIds))
                                } else {
                                    responseCode = NkOps.DEVICE_PROP_NOT_SUPPORTED
                                }
                            }
                            NkOps.GetStorageIDs -> {
                                writeData(s, encodeIntArray(storageIds))
                            }
                            NkOps.GetStorageInfo -> {
                                val storageId = request.params.firstOrNull() ?: 0
                                if (storageId in storageIds) {
                                    writeData(s, storageInfo)
                                } else {
                                    responseCode = 0x2013 // Store_Not_Available
                                }
                            }
                            NkOps.VENDOR_952B -> {
                                writeData(s, "0400000005000707".hexToByteArray())
                            }
                            NkOps.GetLiveViewImageEx -> {
                                writeData(s, MOCK_JPEG)
                            }
                            NkOps.GetFhdPicture -> {
                                val fhd = fhdBytes
                                if (fhd == null) {
                                    responseCode = NkOps.NO_FULLHD_PRESENT
                                } else {
                                    writeData(s, fhd)
                                }
                            }
                            NkOps.GetDevicePropValue -> {
                                val code = request.params.firstOrNull() ?: 0
                                val value = when (code) {
                                    0x5001 -> byteArrayOf(batteryPercent.toByte())
                                    0xD0E0 -> byteArrayOf(
                                        (lensId and 0xFF).toByte(),
                                        ((lensId shr 8) and 0xFF).toByte(),
                                    )
                                    0xD0E1 -> byteArrayOf(lensSort.toByte())
                                    0x500F -> byteArrayOf(0x64, 0x00)
                                    0x500D -> byteArrayOf(0x10, 0x27, 0, 0)
                                    0x5007 -> byteArrayOf(0x20, 0x03)
                                    else -> byteArrayOf(0, 0)
                                }
                                writeData(s, value)
                            }
                            NkOps.GetDevicePropDesc -> {
                                val code = request.params.firstOrNull() ?: 0
                                val values = when (code) {
                                    0x500F -> listOf(100L, 200L, 400L)
                                    0x500D -> listOf(156L, 313L, 625L)
                                    0x5007 -> listOf(280L, 400L, 560L)
                                    else -> emptyList()
                                }
                                val dts = if (code == 0x500D) 4 else 2
                                val type = if (code == 0x500D) 0x0006 else 0x0004
                                val payload = ByteBuffer
                                    .allocate(2 + 2 + 1 + dts + dts + 1 + 2 + values.size * dts)
                                    .order(ByteOrder.LITTLE_ENDIAN)
                                payload.putShort(code.toShort())
                                payload.putShort(type.toShort())
                                payload.put(1)
                                values.firstOrNull()?.let { putValue(payload, dts, it) } ?: ByteArray(dts)
                                values.firstOrNull()?.let { putValue(payload, dts, it) } ?: ByteArray(dts)
                                payload.put(2)
                                payload.putShort(values.size.toShort())
                                values.forEach { putValue(payload, dts, it) }
                                writeData(s, payload.array())
                            }
                            NkOps.GetObjectHandles -> {
                                // 参数2为格式过滤（-1/0 = 全部），对齐真机 GetObjectHandles 行为
                                val format = request.params.getOrElse(1) { 0 }
                                val matched = objects.filter {
                                    format == 0 || format == -1 || it.format == format
                                }
                                val handles = ByteBuffer.allocate(4 + matched.size * 4)
                                    .order(ByteOrder.LITTLE_ENDIAN)
                                    .putInt(matched.size)
                                    .apply { matched.forEach { putInt(it.handle) } }
                                    .array()
                                writeData(s, handles)
                            }
                            NkOps.GetObjectInfo -> {
                                val handle = request.params.firstOrNull() ?: 0
                                val obj = objects.firstOrNull { it.handle == handle } ?: objects.first()
                                val format = obj.format
                                val ext = when (format) {
                                    0x3801 -> "JPG"
                                    0xB200 -> "HIF"
                                    else -> "NEF"
                                }
                                val size = bytesFor(obj.handle).size
                                val sizeBytes = ByteBuffer.allocate(4)
                                    .order(ByteOrder.LITTLE_ENDIAN)
                                    .putInt(size)
                                    .array()
                                val info = byteArrayOf(
                                    0, 0, 0, 1, // storage
                                    (format and 0xFF).toByte(), ((format shr 8) and 0xFF).toByte(), // format (LE)
                                    0, 0, // protection
                                ) + sizeBytes + byteArrayOf(
                                    0, 0, 0, 0, 0, 0, 0, 0, // thumb
                                    0x80.toByte(), 2, 0, 0, // w 640 (LE)
                                    0xA8.toByte(), 1, 0, 0, // h 424 (LE)
                                    0, 0, 0, 0x18, // bit depth
                                    0, 0, 0, 2, // parent
                                    0, 0, 0, 0, 0, 0, 0, 0, // assoc type + desc + seq
                                ) + "DSC_%04d.%s".format(obj.handle, ext).toByteArray(Charsets.UTF_16LE) +
                                    byteArrayOf(0, 0) + "2026:08:06 12:00:00".toByteArray(Charsets.UTF_16LE) +
                                    byteArrayOf(0, 0)
                                writeData(s, info)
                            }
                            NkOps.GetThumb,
                            NkOps.GetLargeThumb -> {
                                val handle = request.params.firstOrNull() ?: 0
                                writeData(s, bytesFor(handle))
                            }
                            NkOps.GetObject -> {
                                val handle = request.params.firstOrNull() ?: 0
                                writeData(s, bytesFor(handle))
                            }
                        }
                        val response = encodeResponse(request, responseCode, responseParams)
                        writeFrame(s, PtpIpCodec.encodeFrame(7, response))
                    }
                    13 -> writeFrame(s, PtpIpCodec.encodeFrame(14, byteArrayOf()))
                    else -> Unit
                }
            }
        }
    }

    private fun writeData(socket: Socket, bytes: ByteArray) {
        val session = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(1).array()
        val start = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1)
            .putLong(bytes.size.toLong())
            .array()
        writeFrame(socket, PtpIpCodec.encodeFrame(9, start))
        if (bytes.isEmpty()) return
        val split = bytes.size / 2
        if (split > 0) {
            writeFrame(socket, PtpIpCodec.encodeFrame(10, session + bytes.copyOfRange(0, split)))
            writeFrame(socket, PtpIpCodec.encodeFrame(12, session + bytes.copyOfRange(split, bytes.size)))
        } else {
            writeFrame(socket, PtpIpCodec.encodeFrame(12, session + bytes))
        }
    }

    private fun decodeClientName(payload: ByteArray): String {
        // 结构：uuid(16) + name(UTF-16) + null(2) + bufferSize(4)
        val nameBytes = payload.copyOfRange(16, payload.size - 6)
        val charset = if (nameBytes.isNotEmpty() && nameBytes[0] == 0.toByte()) {
            Charsets.UTF_16BE
        } else {
            Charsets.UTF_16LE
        }
        return String(nameBytes, charset)
    }

    private fun readFrame(input: InputStream): PtpIpFrame? {
        val header = ByteArray(PtpIpCodec.HEADER_SIZE)
        var read = 0
        while (read < header.size) {
            val n = input.read(header, read, header.size - read)
            if (n < 0) return null
            if (n == 0) continue
            read += n
        }
        val length = littleEndianInt(header, 0)
        val packetType = littleEndianInt(header, 4)
        val body = ByteArray(length - PtpIpCodec.HEADER_SIZE)
        var bodyRead = 0
        while (bodyRead < body.size) {
            val n = input.read(body, bodyRead, body.size - bodyRead)
            if (n < 0) return null
            if (n == 0) continue
            bodyRead += n
        }
        return PtpIpFrame(packetType, length, body)
    }

    private fun writeFrame(socket: Socket, frame: ByteArray) {
        socket.getOutputStream().write(frame)
        socket.getOutputStream().flush()
    }

    private fun littleEndianInt(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun u32(value: Int): Long = value.toLong() and 0xFFFFFFFFL

    override fun close() {
        server.close()
        acceptThread.join(1_000)
        clientSockets.forEach { runCatching { it.close() } }
        clientSockets.clear()
        executor.shutdownNow()
        executor.awaitTermination(2, TimeUnit.SECONDS)
    }

    companion object {
        val MOCK_JPEG = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0xFF.toByte(), 0xD9.toByte(),
        )

        val MOCK_STORAGE_INFO: ByteArray = buildStorageInfo(
            maxCapacity = 256L * 1024 * 1024 * 1024,
            freeSpace = 128L * 1024 * 1024 * 1024,
            freeImages = 12345,
            volumeLabel = "NIKON Z50II",
        )

        val MOCK_DEVICE_INFO: ByteArray = buildDeviceInfo()

        fun buildDeviceInfo(
            manufacturer: String = "Nikon Corporation",
            model: String = "Z50_2",
            version: String = "V1.04",
            serial: String = "00000000000000000000000008095684",
        ): ByteArray {
            val header = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0x64) // StandardVersion
                .putInt(-1) // VendorExtensionID
                .putShort(0x6e) // VendorExtensionVersion
                .array()
            val functionalMode = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(0)
                .array()
            return header +
                ptpString("Microsoft.com/DeviceServices: 1.0") +
                functionalMode +
                u16Array(listOf(0x1001, 0x1002, 0x1003, 0x1004, 0x1005, 0x1014, 0x1015, 0x101B, 0x9431)) +
                u16Array(emptyList()) +
                u16Array(listOf(0x5001, 0x5007, 0x500D, 0x500F, 0xD0E0, 0xD0E1)) +
                u16Array(emptyList()) +
                u16Array(emptyList()) +
                ptpString(manufacturer) +
                ptpString(model) +
                ptpString(version) +
                ptpString(serial)
        }

        fun buildStorageInfo(
            maxCapacity: Long,
            freeSpace: Long,
            freeImages: Int,
            accessCapability: Int = 2,
            volumeLabel: String = "",
        ): ByteArray {
            val head = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN)
                .putShort(4) // StorageType: Removable RAM
                .putShort(3) // FilesystemType
                .putShort(accessCapability.toShort())
                .putLong(maxCapacity)
                .putLong(freeSpace)
                .putInt(freeImages)
                .array()
            return head + byteArrayOf(0) + ptpString(volumeLabel)
        }

        private fun u16Array(values: List<Int>): ByteArray {
            val buffer = ByteBuffer.allocate(4 + values.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(values.size)
            values.forEach { buffer.putShort(it.toShort()) }
            return buffer.array()
        }

        private fun encodeIntArray(values: List<Int>): ByteArray {
            val buffer = ByteBuffer.allocate(4 + values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
            buffer.putInt(values.size)
            values.forEach { buffer.putInt(it) }
            return buffer.array()
        }

        private fun ptpString(value: String): ByteArray {
            if (value.isEmpty()) return byteArrayOf(0)
            val text = value.toByteArray(Charsets.UTF_16LE)
            return byteArrayOf((value.length + 1).toByte()) +
                text +
                byteArrayOf(0, 0)
        }

        private fun putValue(buffer: ByteBuffer, dts: Int, value: Long) {
            if (dts == 2) buffer.putShort(value.toShort()) else buffer.putInt(value.toInt())
        }
    }
}

private fun encodeResponse(
    request: CommandRequest,
    code: Int = NkOps.OK,
    params: List<Long> = emptyList(),
): ByteArray {
    val buffer = ByteBuffer.allocate(6 + params.size * 4).order(ByteOrder.LITTLE_ENDIAN)
    buffer.putShort(code.toShort())
    buffer.putInt(request.txn)
    params.forEach { buffer.putInt((it and 0xFFFFFFFFL).toInt()) }
    return buffer.array()
}

private fun String.hexToByteArray(): ByteArray =
    chunked(2).map { it.toInt(16).toByte() }.toByteArray()
