package com.niconn.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class CommandRequest(
    val session: Int,
    val opcode: Int,
    val txn: Int,
    val params: List<Int>,
)

data class CommandResponse(
    val code: Int,
    val txn: Int,
    val param: Int,
    val data: ByteArray = ByteArray(0),
    /** 完整 32 位响应参数列表（type 7 载荷：code(2) + txn(4) + params(4×N)）。 */
    val params: List<Long> = emptyList(),
)

object NkCommandCodec {
    fun encodeRequest(request: CommandRequest): ByteArray {
        val buffer = ByteBuffer.allocate(10 + request.params.size * 4)
            .order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(request.session)
        buffer.putShort(request.opcode.toShort())
        buffer.putInt(request.txn) // 抓包小事务号时高 2 字节为 0，与旧布局逐字节一致
        request.params.forEach { buffer.putInt(it) }
        return buffer.array()
    }

    fun decodeRequest(payload: ByteArray): CommandRequest {
        require(payload.size >= 10) { "request payload too short: ${payload.size}" }
        require((payload.size - 10) % 4 == 0) { "request params not 4-byte aligned" }
        val buffer = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val session = buffer.int
        val opcode = buffer.short.toInt() and 0xFFFF
        val txn = buffer.int
        val count = (payload.size - 10) / 4
        val params = List(count) { buffer.int }
        return CommandRequest(session, opcode, txn, params)
    }

    fun decodeResponse(payload: ByteArray): CommandResponse {
        // 标准 PTP/IP type 7：ResponseCode(2) + TransactionID(4 LE) + ResponseParameter(4×N LE)。
        // 之前的实现把 4 字节事务号的后 2 字节当成 param，导致 GetPartialObjectEx 等
        // 带 32/64 位响应参数的命令读不到真实值。
        require(payload.size >= 6) { "response payload too short: ${payload.size}" }
        val buffer = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN)
        val code = buffer.short.toInt() and 0xFFFF
        val txn = buffer.int
        val params = ArrayList<Long>()
        while (buffer.remaining() >= 4) {
            params += buffer.int.toLong() and 0xFFFFFFFFL
        }
        return CommandResponse(
            code = code,
            txn = txn,
            param = params.firstOrNull()?.toInt() ?: 0,
            params = params,
        )
    }
}
