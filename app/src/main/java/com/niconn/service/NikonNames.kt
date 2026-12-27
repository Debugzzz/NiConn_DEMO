package com.niconn.service

/**
 * 尼康相机 / 镜头名称映射。
 *
 * - 相机型号：DeviceInfo 的 Model 是固件内部代码（如 `Z50_2`），展示时转成 `Nikon Z50II`。
 * - 镜头型号：PTP 属性 LensID（0xD0E0，UINT16）对应尼康 Z 卡口镜头 ID，
 *   映射表与 ExifTool Nikon.pm 的 Z 镜头 LensID 表保持一致（含增距镜组合）。
 */
object NikonNames {
    private val zModelCode = Regex("^Z\\s*(\\d+)_(\\d+)([A-Za-z]*)$", RegexOption.IGNORE_CASE)
    private val zSingleCode = Regex("^Z_?(\\d+)([A-Za-z]*)$", RegexOption.IGNORE_CASE)
    private val zLetterCode = Regex("^Z[ _]?([A-Za-z]+)$", RegexOption.IGNORE_CASE)
    private val serialModelCode = Regex("^(Z\\s*\\d+_\\d+)(?:_\\d+)?$", RegexOption.IGNORE_CASE)

    /** 由 DeviceInfo 的厂商 + 型号代码生成展示名称，如 `Nikon Z50II`。 */
    fun formatModel(manufacturer: String?, model: String?): String? {
        val raw = model?.trim()?.trimEnd('\u0000')?.takeIf { it.isNotEmpty() } ?: return null
        val pretty = prettifyModelCode(raw)
        val brand = formatBrand(manufacturer) ?: if (pretty.startsWith("Z", ignoreCase = true)) "Nikon" else null
        return if (brand != null && !pretty.startsWith(brand, ignoreCase = true)) "$brand $pretty" else pretty
    }

    /** 兜底：从 Init ACK 的 `<型号>_<序列号>`（如 `Z50_2_8095684`）推断型号。 */
    fun formatModelFromSerial(modelSerial: String?): String? {
        val raw = modelSerial?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val match = serialModelCode.matchEntire(raw) ?: return null
        return formatModel(null, match.groupValues[1])
    }

    /**
     * DeviceInfo 的序列号固定补零到 32 位（如 `00000000000000000000000008095684`），
     * 展示时去掉纯数字序列号的前导 0；非纯数字序列号原样保留。
     */
    fun formatSerial(raw: String?): String? {
        val text = raw?.trim()?.trimEnd('\u0000')?.takeIf { it.isNotEmpty() } ?: return null
        if (text.length <= 1 || !text.all { it.isDigit() }) return text
        return text.trimStart('0').ifEmpty { "0" }
    }

    private fun prettifyModelCode(raw: String): String {
        // Z50_2 → Z50II、Z6_3 → Z6III、Z5_2C → Z5IIC、Z7_2 → Z7II
        zModelCode.matchEntire(raw)?.let { match ->
            val roman = when (match.groupValues[2]) {
                "2" -> "II"
                "3" -> "III"
                "4" -> "IV"
                else -> match.groupValues[2]
            }
            return "Z${match.groupValues[1]}$roman${match.groupValues[3].uppercase()}"
        }
        // Z_9 → Z9、Z_70 → Z70、Z50II → Z50II
        zSingleCode.matchEntire(raw)?.let { match ->
            return "Z${match.groupValues[1]}${match.groupValues[2].uppercase()}"
        }
        // Z_f → Zf、Z_fc → Zfc、Z_R → ZR；其它字母后缀机型保持品牌大小写规范
        zLetterCode.matchEntire(raw)?.let { match ->
            val letters = match.groupValues[1].uppercase()
            return if (letters == "R") "ZR" else "Z" + letters.lowercase()
        }
        return raw
    }

    private val legalSuffix = Regex(
        "(?i)\\s+(corporation|corp\\.?|inc\\.?|ltd\\.?|co\\.?,?\\s*ltd\\.?|gmbh)$",
    )

    private fun formatBrand(manufacturer: String?): String? {
        val raw = manufacturer?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            raw.contains("nikon", ignoreCase = true) -> "Nikon"
            else -> raw.replace(legalSuffix, "").trim().takeIf { it.isNotEmpty() }
        }
    }

    /** PTP LensID（0xD0E0）→ 镜头型号；未知 ID 返回 null。 */
    fun lensName(lensId: Int): String? = Z_LENS_NAMES[lensId]

    private val Z_LENS_NAMES: Map<Int, String> = mapOf(
        1 to "NIKKOR Z 24-70mm f/4 S",
        2 to "NIKKOR Z 14-30mm f/4 S",
        4 to "NIKKOR Z 35mm f/1.8 S",
        8 to "NIKKOR Z 58mm f/0.95 S Noct",
        9 to "NIKKOR Z 50mm f/1.8 S",
        11 to "NIKKOR Z DX 16-50mm f/3.5-6.3 VR",
        12 to "NIKKOR Z DX 50-250mm f/4.5-6.3 VR",
        13 to "NIKKOR Z 24-70mm f/2.8 S",
        14 to "NIKKOR Z 85mm f/1.8 S",
        15 to "NIKKOR Z 24mm f/1.8 S",
        16 to "NIKKOR Z 70-200mm f/2.8 VR S",
        17 to "NIKKOR Z 20mm f/1.8 S",
        18 to "NIKKOR Z 24-200mm f/4-6.3 VR",
        21 to "NIKKOR Z 50mm f/1.2 S",
        22 to "NIKKOR Z 24-50mm f/4-6.3",
        23 to "NIKKOR Z 14-24mm f/2.8 S",
        24 to "NIKKOR Z MC 105mm f/2.8 VR S",
        25 to "NIKKOR Z 40mm f/2",
        26 to "NIKKOR Z DX 18-140mm f/3.5-6.3 VR",
        27 to "NIKKOR Z MC 50mm f/2.8",
        28 to "NIKKOR Z 100-400mm f/4.5-5.6 VR S",
        29 to "NIKKOR Z 28mm f/2.8",
        30 to "NIKKOR Z 400mm f/2.8 TC VR S",
        31 to "NIKKOR Z 24-120mm f/4 S",
        32 to "NIKKOR Z 800mm f/6.3 VR S",
        35 to "NIKKOR Z 28-75mm f/2.8",
        36 to "NIKKOR Z 400mm f/4.5 VR S",
        37 to "NIKKOR Z 600mm f/4 TC VR S",
        38 to "NIKKOR Z 85mm f/1.2 S",
        39 to "NIKKOR Z 17-28mm f/2.8",
        40 to "NIKKOR Z 26mm f/2.8",
        41 to "NIKKOR Z DX 12-28mm f/3.5-5.6 PZ VR",
        42 to "NIKKOR Z 180-600mm f/5.6-6.3 VR",
        43 to "NIKKOR Z DX 24mm f/1.7",
        44 to "NIKKOR Z 70-180mm f/2.8",
        45 to "NIKKOR Z 600mm f/6.3 VR S",
        46 to "NIKKOR Z 135mm f/1.8 S Plena",
        47 to "NIKKOR Z 35mm f/1.2 S",
        48 to "NIKKOR Z 28-400mm f/4-8 VR",
        49 to "NIKKOR Z 28-135mm f/4 PZ",
        50 to "NIKKOR Z 24-70mm f/2.8 S II",
        51 to "NIKKOR Z 35mm f/1.4",
        52 to "NIKKOR Z 50mm f/1.4",
        54 to "NIKKOR Z 70-200mm f/2.8 VR S II",
        57 to "NIKKOR Z 24-105mm f/4-7.1",
        58 to "NIKKOR Z 120-300mm f/2.8 TC VR S",
        2305 to "Laowa FFII 10mm F2.8 C&D Dreamer",
        32768 to "NIKKOR Z 400mm f/2.8 TC VR S + TC-1.4x",
        32769 to "NIKKOR Z 600mm f/4 TC VR S + TC-1.4x",
        32770 to "NIKKOR Z 120-300mm f/2.8 TC VR S + TC-1.4x",
    )
}
