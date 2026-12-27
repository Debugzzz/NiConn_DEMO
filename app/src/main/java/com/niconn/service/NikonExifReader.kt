package com.niconn.service

/** 从照片头部 EXIF 读出的相机信息（快门次数 / 镜头型号）。 */
internal data class NikonImageExif(
    val shutterCount: Long? = null,
    val lensModel: String? = null,
)

/**
 * 轻量 Nikon EXIF 解析器：只依赖文件起始若干字节，用于连接后读取：
 * - 快门次数：Nikon MakerNote（Type 3，内嵌 TIFF）标签 0x00A7（ShutterCount）；
 *   缺失时回退 0x0037（MechanicalShutterCount）。
 * - 镜头型号：Exif IFD 标签 0xA434（LensModel）。
 *
 * 支持 JPEG（APP1 Exif 段）与 NEF/TIFF 容器；不依赖 Android 框架，可在 JVM 单测。
 */
internal object NikonExifReader {
    private const val TAG_EXIF_IFD = 0x8769
    private const val TAG_MAKER_NOTE = 0x927C
    private const val TAG_LENS_MODEL = 0xA434
    private const val TAG_SHUTTER_COUNT = 0x00A7
    private const val TAG_MECH_SHUTTER_COUNT = 0x0037
    private const val MAX_IFD_ENTRIES = 512
    private const val MAX_DEPTH = 6

    fun parse(data: ByteArray): NikonImageExif? {
        val tiffStart = findTiffStart(data) ?: return null
        val little = when {
            data[tiffStart] == 'I'.code.toByte() && data[tiffStart + 1] == 'I'.code.toByte() -> true
            data[tiffStart] == 'M'.code.toByte() && data[tiffStart + 1] == 'M'.code.toByte() -> false
            else -> return null
        }
        if (u16(data, tiffStart + 2, little) != 42) return null
        val ifd0 = u32(data, tiffStart + 4, little)
        if (ifd0 <= 0) return null
        val state = State()
        parseIfd(data, tiffStart, ifd0, little, 0, HashSet(), state)
        val shutter = state.shutterCount ?: state.mechanicalShutterCount
        val lens = state.lensModel?.trim()?.takeIf { it.isNotEmpty() }
        if (shutter == null && lens == null) return null
        return NikonImageExif(shutterCount = shutter, lensModel = lens)
    }

    private class State {
        var shutterCount: Long? = null
        var mechanicalShutterCount: Long? = null
        var lensModel: String? = null
    }

    /** 定位 TIFF 头：NEF 直接在文件头；JPEG 取 APP1 `Exif\0\0` 之后。 */
    private fun findTiffStart(data: ByteArray): Int? {
        if (isTiffHeader(data, 0)) return 0
        if (data.size < 4 || data[0] != 0xFF.toByte() || data[1] != 0xD8.toByte()) return null
        var pos = 2
        while (pos + 2 < data.size) {
            if (data[pos] != 0xFF.toByte()) {
                pos++
                continue
            }
            while (pos < data.size && data[pos] == 0xFF.toByte()) pos++
            if (pos >= data.size) return null
            val marker = data[pos++].toInt() and 0xFF
            when {
                marker == 0xD8 || marker == 0x01 || marker in 0xD0..0xD7 -> Unit
                marker == 0xD9 || marker == 0xDA -> return null
                else -> {
                    if (pos + 2 > data.size) return null
                    val len = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
                    if (len < 2 || pos + len > data.size) return null
                    if (marker == 0xE1 && len >= 8) {
                        val payload = pos + 2
                        if (data[payload] == 'E'.code.toByte() &&
                            data[payload + 1] == 'x'.code.toByte() &&
                            data[payload + 2] == 'i'.code.toByte() &&
                            data[payload + 3] == 'f'.code.toByte() &&
                            data[payload + 4] == 0.toByte() &&
                            data[payload + 5] == 0.toByte()
                        ) {
                            val tiff = payload + 6
                            if (isTiffHeader(data, tiff)) return tiff
                        }
                    }
                    pos += len
                }
            }
        }
        return null
    }

    private fun isTiffHeader(data: ByteArray, off: Int): Boolean {
        if (off < 0 || off + 8 > data.size) return false
        val a = data[off]
        val b = data[off + 1]
        val le = a == 'I'.code.toByte() && b == 'I'.code.toByte() && u16(data, off + 2, true) == 42
        val be = a == 'M'.code.toByte() && b == 'M'.code.toByte() && u16(data, off + 2, false) == 42
        return le || be
    }

    private fun parseIfd(
        data: ByteArray,
        base: Int,
        ifdOffset: Long,
        little: Boolean,
        depth: Int,
        visited: MutableSet<Long>,
        state: State,
    ) {
        if (depth > MAX_DEPTH || ifdOffset <= 0) return
        val absLong = base.toLong() + ifdOffset
        if (absLong < 0 || absLong + 2 > data.size) return
        if (!visited.add(absLong)) return
        val abs = absLong.toInt()
        val count = u16(data, abs, little)
        if (count <= 0 || count > MAX_IFD_ENTRIES) return
        val entriesEnd = abs + 2L + count * 12L
        if (entriesEnd + 4 > data.size) return

        for (i in 0 until count) {
            val entry = abs + 2 + i * 12
            val tag = u16(data, entry, little)
            val type = u16(data, entry + 2, little)
            val countVal = u32(data, entry + 4, little)
            val elem = typeSize(type)
            if (elem <= 0 || countVal <= 0) continue
            val total = elem.toLong() * countVal
            if (total <= 0 || total > 16L * 1024 * 1024) continue

            when (tag) {
                TAG_EXIF_IFD -> {
                    val ptr = readUnsigned(data, entry + 8, type, little) ?: continue
                    if (ptr > 0) parseIfd(data, base, ptr, little, depth + 1, visited, state)
                }
                TAG_MAKER_NOTE -> {
                    val makerAbs = if (total <= 4) {
                        entry + 8L
                    } else {
                        base.toLong() + u32(data, entry + 8, little)
                    }
                    if (makerAbs >= 0 && makerAbs < data.size) {
                        parseMakerNote(data, makerAbs.toInt(), total.toInt(), depth + 1, state)
                    }
                }
                TAG_LENS_MODEL -> {
                    if (state.lensModel.isNullOrBlank()) {
                        val strAbs = if (total <= 4) entry + 8L else base.toLong() + u32(data, entry + 8, little)
                        if (strAbs >= 0 && strAbs + total <= data.size) {
                            val raw = String(data, strAbs.toInt(), total.toInt(), Charsets.UTF_8)
                            state.lensModel = raw.substringBefore('\u0000').trim().takeIf { it.isNotEmpty() }
                        }
                    }
                }
                TAG_SHUTTER_COUNT, TAG_MECH_SHUTTER_COUNT -> {
                    // 一般位于 MakerNote 内嵌 IFD；若外层直接出现也兼容读取。
                    val value = if (total <= 4) {
                        readUnsigned(data, entry + 8, type, little)
                    } else {
                        val off = base.toLong() + u32(data, entry + 8, little)
                        if (off >= 0 && off + elem <= data.size) {
                            readUnsigned(data, off.toInt(), type, little)
                        } else {
                            null
                        }
                    } ?: continue
                    if (tag == TAG_SHUTTER_COUNT) state.shutterCount = value
                    else if (state.mechanicalShutterCount == null) state.mechanicalShutterCount = value
                }
            }
        }

        val nextPos = abs + 2 + count * 12
        val next = u32(data, nextPos, little)
        if (next > 0 && next != ifdOffset) {
            parseIfd(data, base, next, little, depth + 1, visited, state)
        }
    }

    /**
     * Nikon Type 3 MakerNote：`Nikon\0` + 版本 + 内嵌 TIFF 头（通常在偏移 10）。
     * 找到内嵌 TIFF 头后以它为基准解析 IFD（内部偏移相对内嵌 TIFF 起点）。
     */
    private fun parseMakerNote(data: ByteArray, makerAbs: Int, size: Int, depth: Int, state: State) {
        if (depth > MAX_DEPTH || size < 8) return
        val end = minOf(data.size, makerAbs + size)
        val scanEnd = minOf(end - 8, makerAbs + 64)
        var pos = makerAbs
        while (pos <= scanEnd) {
            if (isTiffHeader(data, pos)) {
                val little = data[pos] == 'I'.code.toByte()
                val ifd = u32(data, pos + 4, little)
                parseIfd(data, pos, ifd, little, depth + 1, HashSet(), state)
                return
            }
            pos++
        }
    }

    private fun readUnsigned(data: ByteArray, off: Int, type: Int, little: Boolean): Long? {
        val size = typeSize(type)
        if (size <= 0 || off < 0 || off + size > data.size) return null
        return when (type) {
            1, 6, 7 -> data[off].toLong() and 0xFF
            3, 8 -> u16(data, off, little).toLong()
            4, 9, 13 -> u32(data, off, little)
            else -> null
        }
    }

    private fun typeSize(type: Int): Int = when (type) {
        1, 2, 6, 7 -> 1
        3, 8 -> 2
        4, 9, 11, 13 -> 4
        5, 10, 12 -> 8
        else -> 0
    }

    private fun u16(data: ByteArray, off: Int, little: Boolean): Int {
        val a = data[off].toInt() and 0xFF
        val b = data[off + 1].toInt() and 0xFF
        return if (little) a or (b shl 8) else (a shl 8) or b
    }

    private fun u32(data: ByteArray, off: Int, little: Boolean): Long {
        val b0 = data[off].toLong() and 0xFF
        val b1 = data[off + 1].toLong() and 0xFF
        val b2 = data[off + 2].toLong() and 0xFF
        val b3 = data[off + 3].toLong() and 0xFF
        return if (little) {
            b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        } else {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }
}
