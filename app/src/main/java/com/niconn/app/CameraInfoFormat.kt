package com.niconn.app

import java.text.NumberFormat
import java.util.Locale

/** 相机信息展示用的数值格式化。 */
internal fun formatCount(value: Long): String =
    NumberFormat.getIntegerInstance(Locale.US).format(value)

/** 存储容量：按 1024 进制换算，GB 保留 1 位小数并去掉多余的 .0。 */
internal fun formatStorageBytes(bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    val kib = 1024.0
    val mib = kib * 1024.0
    val gib = mib * 1024.0
    return when {
        safe >= 1024L * 1024 * 1024 -> {
            val value = safe / gib
            "${trimDecimal(String.format(Locale.US, "%.1f", value))} GB"
        }
        safe >= 1024L * 1024 -> {
            val value = safe / mib
            "${trimDecimal(String.format(Locale.US, "%.1f", value))} MB"
        }
        else -> "${safe / 1024L} KB"
    }
}

private fun trimDecimal(text: String): String =
    if (text.contains('.')) text.trimEnd('0').trimEnd('.') else text

/** 相机主视觉大标题：去掉重复的 Nikon 品牌前缀，如 `Nikon Z50II` → `Z50II`。 */
internal fun formatHeroModel(raw: String?): String? {
    val value = raw?.trim()?.trimEnd('\u0000')?.takeIf { it.isNotEmpty() } ?: return null
    if (value.startsWith("Nikon ", ignoreCase = true)) {
        val rest = value.substring(6).trim()
        if (rest.isNotEmpty()) return rest
    }
    return value
}

/** 固件展示：`V1.04` → `Ver. 1.04`；已有 `Ver.` 前缀时原样保留。 */
internal fun formatFirmwareVersion(raw: String?): String? {
    val value = raw?.trim()?.trimEnd('\u0000')?.takeIf { it.isNotEmpty() } ?: return null
    if (value.startsWith("Ver.", ignoreCase = true)) return value
    val body = value.trimStart('V', 'v').trim()
    return "Ver. $body"
}
