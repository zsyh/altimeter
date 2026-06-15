package com.zsyhh.altimeter

import android.content.Context
import android.hardware.SensorManager

/**
 * 应用偏好设置的统一读写入口：修正海压（QNH）、A-GPS/后台定位开关、
 * 垂直速度回归窗口（气压页 / GPS 页各一）。
 */
object Prefs {

    private const val FILE = "altimeter_prefs"
    private const val KEY_QNH = "qnh_hpa"
    private const val KEY_AGPS = "agps_enabled"
    private const val KEY_BG_LOCATION = "bg_location_enabled"
    private const val KEY_BARO_WINDOW = "baro_vspeed_window_sec"
    private const val KEY_GPS_WINDOW = "gps_vspeed_window_sec"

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

    // ---- 垂直速度回归窗口（秒）：见 RateEstimator。两页独立，越大越平滑、时延越大 ----

    const val DEFAULT_BARO_WINDOW: Float = 4f
    const val MIN_BARO_WINDOW: Float = 2f
    const val MAX_BARO_WINDOW: Float = 10f

    const val DEFAULT_GPS_WINDOW: Float = 6f
    const val MIN_GPS_WINDOW: Float = 3f
    const val MAX_GPS_WINDOW: Float = 12f

    /** 气压高度页垂直速度回归窗口（秒），已按合理范围夹取。 */
    fun getBaroWindow(context: Context): Float =
        prefs(context).getFloat(KEY_BARO_WINDOW, DEFAULT_BARO_WINDOW)
            .coerceIn(MIN_BARO_WINDOW, MAX_BARO_WINDOW)

    fun setBaroWindow(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_BARO_WINDOW, value).apply()
    }

    /** GPS 高度页垂直速度回归窗口（秒），已按合理范围夹取。 */
    fun getGpsWindow(context: Context): Float =
        prefs(context).getFloat(KEY_GPS_WINDOW, DEFAULT_GPS_WINDOW)
            .coerceIn(MIN_GPS_WINDOW, MAX_GPS_WINDOW)

    fun setGpsWindow(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_GPS_WINDOW, value).apply()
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
