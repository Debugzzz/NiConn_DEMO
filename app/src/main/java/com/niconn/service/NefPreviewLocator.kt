package com.niconn.service

import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile

/** 对象文件内的一段字节范围（NEF 内嵌 JPEG 预览）。 */
internal data class PreviewRange(val offset: Long, val length: Long)

/**
 * NEF（TIFF 容器）内嵌 JPEG 预览定位器。
 *
 * 只通过分段读取（GetPartialObjectEx）访问文件头与 IFD，不下载整张 RAW：
 * - 解析 TIFF header / IFD0 / next IFD / SubIFD / ExifIFD
 * - 读取 0x0201/0x0202（JPEGInterchangeFormat/Length）、0x0111/0x0117（Strip）
 * - 解析 Nikon MakerNote 内嵌的 TIFF（若存在）
 * 候选段会校验 SOI/EOI，返回长度最大的合法 JPEG 段。
 */
internal object NefPreviewLocator {
    private const val PROBE_SIZE = 64 * 1024
    private const val MIN_PREVIEW = 1024
    private const val MAX_IFD_ENTRIES = 512
    private const val MAX_DEPTH = 6
    private const val MAX_VALUE_COUNT = 100_000L

    /**
     * @param fileSize 对象总字节数（ObjectInfo.compressedSize）
     * @param reader 分段读取回调：返回从 offset 起最多 length 字节；越界/失败返回 null
     */
    suspend fun findPreview(
        fileSize: Long,
        reader: suspend (offset: Long, length: Int) -> ByteArray?,
    ): PreviewRange? {
        if (fileSize < 16) return null
        val probeLen = minOf(fileSize, PROBE_SIZE.toLong()).toInt()
        val probe = reader(0, probeLen)?.takeIf { it.size >= 16 } ?: return null
        return Parser(fileSize, probe, reader).parse()
    }

    private class Parser(
        private val fileSize: Long,
        private val probe: ByteArray,
        private val reader: suspend (offset: Long, length: Int) -> ByteArray?,
    ) {
        private val candidates = ArrayList<PreviewRange>()
        private val visitedIfds = HashSet<Long>()

        suspend fun parse(): PreviewRange? {
            val little = when {
                probe[0] == 'I'.code.toByte() && probe[1] == 'I'.code.toByte() -> true
                probe[0] == 'M'.code.toByte() && probe[1] == 'M'.code.toByte() -> false
                else -> return null
            }
            if (u16(probe, 2, little) != 42) return null
            val ifd0 = u32(probe, 4, little)
            if (ifd0 <= 0 || ifd0 >= fileSize) return null
            parseIfd(ifd0, base = 0L, little = little, depth = 0)
            return pickValid()
        }

        private suspend fun pickValid(): PreviewRange? {
            val unique = candidates
                .filter { it.length >= MIN_PREVIEW && it.offset >= 0 && it.offset + it.length <= fileSize }
                .distinct()
                .sortedByDescending { it.length }
            for (c in unique) {
                val head = readAt(c.offset, 2) ?: continue
                val tail = readAt(c.offset + c.length - 2, 2) ?: continue
                if (head.size == 2 && tail.size == 2 &&
                    head[0] == 0xFF.toByte() && head[1] == 0xD8.toByte() &&
                    tail[0] == 0xFF.toByte() && tail[1] == 0xD9.toByte()
                ) {
                    return c
                }
            }
            return null
        }

        private suspend fun parseIfd(ifdOffset: Long, base: Long, little: Boolean, depth: Int) {
            if (depth > MAX_DEPTH) return
            val abs = base + ifdOffset
            if (abs < 0 || abs + 2 > fileSize) return
            if (!visitedIfds.add(abs)) return
            val countBytes = readAt(abs, 2) ?: return
            val count = u16(countBytes, 0, little)
            if (count <= 0 || count > MAX_IFD_ENTRIES) return
            val totalLen = 2 + count * 12 + 4
            if (abs + totalLen > fileSize) return
            val buf = readAt(abs, totalLen) ?: return

            var jpegOffset: Long? = null
            var jpegLength: Long? = null
            var stripOffsets: List<Long>? = null
            var stripCounts: List<Long>? = null

            for (i in 0 until count) {
                val e = 2 + i * 12
                val tag = u16(buf, e, little)
                val type = u16(buf, e + 2, little)
                val countVal = u32(buf, e + 4, little)
                when (tag) {
                    0x0201 -> scalar(buf, e, type, countVal, base, little)?.let { jpegOffset = it }
                    0x0202 -> scalar(buf, e, type, countVal, base, little)?.let { jpegLength = it }
                    0x0111 -> stripOffsets = values(buf, e, type, countVal, base, little)
                    0x0117 -> stripCounts = values(buf, e, type, countVal, base, little)
                    0x014A -> values(buf, e, type, countVal, base, little)?.forEach { sub ->
                        if (sub > 0 && base + sub < fileSize) {
                            parseIfd(sub, base, little, depth + 1)
                        }
                    }
                    0x8769 -> scalar(buf, e, type, countVal, base, little)?.let { exif ->
                        if (exif > 0 && base + exif < fileSize) parseIfd(exif, base, little, depth + 1)
                    }
                    0x927C -> parseMakerNote(buf, e, type, countVal, base, little, depth)
                }
            }

            if (jpegOffset != null && jpegLength != null) {
                addCandidate(base + jpegOffset, jpegLength)
            }
            if (stripOffsets != null && stripCounts != null &&
                stripOffsets.isNotEmpty() && stripOffsets.size == stripCounts.size
            ) {
                // 只接受首尾相接的条带（预览图一般是单 strip）
                var expected = stripOffsets.first()
                var total = 0L
                var contiguous = true
                for (i in stripOffsets.indices) {
                    val cnt = stripCounts[i]
                    if (stripOffsets[i] != expected || cnt < 0) {
                        contiguous = false
                        break
                    }
                    expected += cnt
                    total += cnt
                }
                if (contiguous) addCandidate(base + stripOffsets.first(), total)
            }

            val next = u32(buf, 2 + count * 12, little)
            if (next != 0L && next != ifdOffset) {
                parseIfd(next, base, little, depth + 1)
            }
        }

        private suspend fun parseMakerNote(
            buf: ByteArray,
            entry: Int,
            type: Int,
            count: Long,
            base: Long,
            little: Boolean,
            depth: Int,
        ) {
            if (depth >= MAX_DEPTH) return
            val elemSize = typeSize(type)
            if (elemSize <= 0 || count <= 0 || count > MAX_VALUE_COUNT * 64) return
            val valueSize = elemSize.toLong() * count
            if (valueSize <= 4) return
            val dataAbs = base + u32(buf, entry + 8, little)
            if (dataAbs < 0 || dataAbs >= fileSize) return
            val headLen = minOf(valueSize, 64L).toInt()
            val head = readAt(dataAbs, headLen) ?: return
            var pos = 0
            while (pos + 8 <= head.size) {
                val nestedLittle = when {
                    head[pos] == 'I'.code.toByte() && head[pos + 1] == 'I'.code.toByte() -> true
                    head[pos] == 'M'.code.toByte() && head[pos + 1] == 'M'.code.toByte() -> false
                    else -> {
                        pos++
                        continue
                    }
                }
                if (u16(head, pos + 2, nestedLittle) == 42) {
                    val nestedIfd = u32(head, pos + 4, nestedLittle)
                    val nestedBase = dataAbs + pos
                    if (nestedIfd > 0 && nestedBase + nestedIfd < fileSize) {
                        parseIfd(nestedIfd, nestedBase, nestedLittle, depth + 1)
                    }
                    return
                }
                pos++
            }
        }

        private suspend fun addCandidate(offset: Long, length: Long) {
            if (length > 0 && offset >= 0 && offset + length <= fileSize) {
                candidates += PreviewRange(offset, length)
            }
        }

        private suspend fun readAt(offset: Long, length: Int): ByteArray? {
            if (offset < 0 || length <= 0 || offset + length > fileSize) return null
            if (offset + length <= probe.size) {
                val o = offset.toInt()
                return probe.copyOfRange(o, o + length)
            }
            val out = ByteArray(length)
            var pos = 0
            while (pos < length) {
                val abs = offset + pos
                if (abs < probe.size) {
                    val take = minOf(length - pos, (probe.size - abs).toInt())
                    System.arraycopy(probe, abs.toInt(), out, pos, take)
                    pos += take
                    continue
                }
                val want = length - pos
                val got = reader(abs, want) ?: return null
                if (got.isEmpty()) return null
                val take = minOf(got.size, want)
                System.arraycopy(got, 0, out, pos, take)
                pos += take
            }
            return out
        }

        private suspend fun scalar(
            buf: ByteArray,
            entry: Int,
            type: Int,
            count: Long,
            base: Long,
            little: Boolean,
        ): Long? = values(buf, entry, type, count, base, little)?.firstOrNull()

        private suspend fun values(
            buf: ByteArray,
            entry: Int,
            type: Int,
            count: Long,
            base: Long,
            little: Boolean,
        ): List<Long>? {
            val elem = typeSize(type)
            if (elem <= 0 || count <= 0 || count > MAX_VALUE_COUNT) return null
            val total = elem.toLong() * count
            if (total > 4L * 1024 * 1024) return null
            val data = if (total <= 4) {
                buf.copyOfRange(entry + 8, entry + 8 + total.toInt())
            } else {
                val off = base + u32(buf, entry + 8, little)
                readAt(off, total.toInt()) ?: return null
            }
            val result = ArrayList<Long>(count.toInt())
            for (i in 0 until count.toInt()) {
                val p = i * elem
                val v = when (type) {
                    1, 2, 6, 7 -> data[p].toLong() and 0xFF
                    3, 8 -> u16(data, p, little).toLong()
                    4, 9, 13 -> u32(data, p, little)
                    else -> return null
                }
                result += v
            }
            return result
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
            return if (little) b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
            else (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }
}

/**
 * 文件版内嵌 JPEG 提取（兜底：定位器失败或未知 RAW 格式时使用）。
 * 流式扫描整文件，不把原始文件读入内存，只按最终范围回读最大 JPEG 段。
 */
internal fun extractLargestEmbeddedJpegFromFile(file: File): ByteArray? {
    val length = file.length()
    if (length < 4 || length > Int.MAX_VALUE) return null
    var bestStart = -1L
    var bestLen = 0L
    var start = -1L
    var pos = 0L
    var prev = -1
    val chunk = ByteArray(64 * 1024)
    FileInputStream(file).use { input ->
        while (true) {
            val n = input.read(chunk)
            if (n < 0) break
            for (i in 0 until n) {
                val b = chunk[i].toInt() and 0xFF
                if (start < 0) {
                    if (prev == 0xFF && b == 0xD8) start = pos - 1
                } else if (prev == 0xFF && b == 0xD9) {
                    val len = pos + 1 - start
                    if (len > bestLen) {
                        bestStart = start
                        bestLen = len
                    }
                    start = -1
                }
                prev = b
                pos++
            }
        }
    }
    if (bestStart < 0 || bestLen <= 0 || bestLen > Int.MAX_VALUE) return null
    val out = ByteArray(bestLen.toInt())
    RandomAccessFile(file, "r").use { raf ->
        raf.seek(bestStart)
        raf.readFully(out)
    }
    return out
}
