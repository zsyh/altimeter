package com.zsyhh.altimeter

import android.content.Context
import android.hardware.SensorManager

/**
 * 应用偏好设置的统一读写入口。
 * 目前仅保存“修正海压（QNH）”，用于把气压换算成海拔高度。
 */
object Prefs {

    private const val FILE = "altimeter_prefs"
    private const val KEY_QNH = "qnh_hpa"
    private const val KEY_AGPS = "agps_enabled"
    private const val KEY_BG_LOCATION = "bg_location_enabled"

    /** 默认海平面标准气压：国际标准大气 1013.25 hPa */
    const val DEFAULT_QNH: Float = SensorManager.PRESSURE_STANDARD_ATMOSPHERE // 1013.25f

    /** 合理的海压输入范围（hPa），用于设置页面校验 */
    const val MIN_QNH: Float = 870f
    const val MAX_QNH: Float = 1085f

    fun getQnh(context: Context): Float =
        prefs(context).getFloat(KEY_QNH, DEFAULT_QNH)

    fun setQnh(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_QNH, value).apply()
    }

    /** 是否启用 A-GPS / 融合定位（默认开）。关闭则强制裸 GPS。 */
    fun isAgpsEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AGPS, true)

    fun setAgpsEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_AGPS, value).apply()
    }

    /** 是否启用后台持续定位（默认开）。 */
    fun isBgLocationEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BG_LOCATION, true)

    fun setBgLocationEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_BG_LOCATION, value).apply()
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
}
