package com.niconn.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream

private fun sampleSizeFor(width: Int, height: Int, maxDim: Int): Int {
    var sample = 1
    if (width <= 0 || height <= 0) return sample
    while (width / sample > maxDim || height / sample > maxDim) {
        sample *= 2
    }
    return sample
}

/** 按目标最大边长降采样解码 JPEG，避免大图 OOM。 */
fun decodeSampled(bytes: ByteArray, maxDim: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDim)
    }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
}

/** 从文件降采样解码（大图缓存/下载临时文件专用，避免整份 JPEG 再进内存）。 */
fun decodeSampledFile(file: File, maxDim: Int): Bitmap? {
    val path = file.absolutePath
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDim)
    }
    return BitmapFactory.decodeFile(path, options)
}

private fun orientationDegrees(exif: ExifInterface): Int = when (
    exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
) {
    ExifInterface.ORIENTATION_ROTATE_90 -> 90
    ExifInterface.ORIENTATION_ROTATE_180 -> 180
    ExifInterface.ORIENTATION_ROTATE_270 -> 270
    else -> 0
}

/** 按 EXIF 方向 + 手动旋转角度解码（竖拍/横拍自动摆正）。 */
fun decodeSampledRotated(bytes: ByteArray, maxDim: Int, extraRotation: Int = 0): Bitmap? {
    val bitmap = decodeSampled(bytes, maxDim) ?: return null
    val exifDegrees = runCatching {
        orientationDegrees(ExifInterface(ByteArrayInputStream(bytes)))
    }.getOrDefault(0)
    val degrees = (exifDegrees + extraRotation) % 360
    if (degrees == 0) return bitmap
    return rotateBitmap(bitmap, degrees)
}

/** 文件版：解码 + EXIF 方向摆正（不在调用处持有原始字节数组）。 */
fun decodeSampledRotatedFile(file: File, maxDim: Int, extraRotation: Int = 0): Bitmap? {
    val bitmap = decodeSampledFile(file, maxDim) ?: return null
    val exifDegrees = runCatching {
        FileInputStream(file).use { orientationDegrees(ExifInterface(it)) }
    }.getOrDefault(0)
    val degrees = (exifDegrees + extraRotation) % 360
    if (degrees == 0) return bitmap
    return rotateBitmap(bitmap, degrees)
}

fun rotateBitmap(bitmap: Bitmap, degrees: Int): Bitmap {
    val matrix = android.graphics.Matrix().apply { postRotate(degrees.toFloat()) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

data class PhotoExif(
    val iso: String?,
    val exposure: String?,
    val fNumber: String?,
    val focal: String?,
    val model: String?,
    val dateTime: String?,
    val make: String? = null,
    val lens: String? = null,
)

/**
 * 从 JPEG/RAW 字节解析拍摄参数（ISO/快门/光圈等都在 EXIF 里，ObjectInfo 没有）。
 * 使用 androidx ExifInterface：支持 PhotographicSensitivity、LensModel、DateTimeOriginal
 * 等尼康实际写入的标签（平台版 ExifInterface 读不到这些字段）。
 */
fun parseExif(bytes: ByteArray): PhotoExif? = try {
    parseExif(ExifInterface(ByteArrayInputStream(bytes)))
} catch (e: Exception) {
    null
}

/** 文件版 EXIF 解析：流式读文件，不把整张图加载进内存。 */
fun parseExifFile(file: File): PhotoExif? = try {
    FileInputStream(file).use { parseExif(ExifInterface(it)) }
} catch (e: Exception) {
    null
}

private fun parseExif(exif: ExifInterface): PhotoExif {
    fun attr(vararg tags: String): String? = tags.firstNotNullOfOrNull { tag ->
        exif.getAttribute(tag)?.trim()?.trimEnd('\u0000')?.trim()?.takeIf { it.isNotEmpty() }
    }
    return PhotoExif(
        iso = attr(
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
            ExifInterface.TAG_ISO_SPEED_RATINGS,
            ExifInterface.TAG_ISO_SPEED,
        ),
        exposure = attr(ExifInterface.TAG_EXPOSURE_TIME),
        fNumber = attr(ExifInterface.TAG_F_NUMBER),
        focal = attr(ExifInterface.TAG_FOCAL_LENGTH),
        model = attr(ExifInterface.TAG_MODEL),
        dateTime = attr(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME),
        make = attr(ExifInterface.TAG_MAKE),
        lens = attr(ExifInterface.TAG_LENS_MODEL),
    )
}
