package com.niconn.app

import androidx.annotation.DrawableRes

/**
 * 相机型号 → Nikon 官方正面产品图映射（EXPEED 7 系列）。
 *
 * 已内置：Z9、Z8、Zf、Z6III、Z5II、Z5IIC、Z50II、Z70、ZR。
 * 型号键统一去空格/下划线/连字符并转大写，同时兼容固件内部代码
 * （如 `Z6_3`、`Z5_2C`、`Z_9`、`Z_f`）与展示名（`Nikon Z6III`、`Zf`）。
 * 未收录机型返回 null，由界面显示通用相机占位图，避免误用其它机型的图片。
 */
internal object CameraProductImages {
    @DrawableRes
    fun drawableFor(modelName: String?): Int? {
        val key = modelName
            ?.trim()
            ?.uppercase()
            ?.replace(" ", "")
            ?.replace("_", "")
            ?.replace("-", "")
            ?.removePrefix("NIKON")
            ?: return null
        return when (key) {
            "Z9" -> R.drawable.camera_nikon_z9_front
            "Z8" -> R.drawable.camera_nikon_z8_front
            "ZF" -> R.drawable.camera_nikon_zf_front
            "Z6III", "Z63" -> R.drawable.camera_nikon_z6iii_front
            "Z5II", "Z52" -> R.drawable.camera_nikon_z5ii_front
            "Z5IIC", "Z52C" -> R.drawable.camera_nikon_z5iic_front
            "Z50II", "Z502" -> R.drawable.camera_nikon_z50ii_front
            "Z70" -> R.drawable.camera_nikon_z70_front
            "ZR" -> R.drawable.camera_nikon_zr_front
            else -> null
        }
    }
}
