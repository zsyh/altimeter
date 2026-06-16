package com.zsyhh.altimeter

import android.location.Location
import android.location.LocationManager
import android.location.OnNmeaMessageListener
import android.os.Build
import java.util.concurrent.Executor

/**
 * 跟踪并计算 MSL（海拔/正高）高度。
 *
 * GPS 原生 [Location.getAltitude] 是 WGS-84 椭球高 h；海拔 H = h − N（N 为大地水准面差距）。
 * - **API 34+**：直接用 [Location.getMslAltitudeMeters]（与本次定位配对，最权威）。
 * - **更旧设备**：注册 NMEA 监听，从 GGA 句子字段 11 取 N，用 h − N 推算。
 *
 * 用法：[start] 注册监听、[stop] 注销（需配对，且调用方持有定位权限并自行 try/catch SecurityException）；
 * 每次定位用 [mslMeters] 取海拔。NMEA 回调在传入 [Executor]（R+）或调用线程的 looper（R 以下）。
 * GPS 页与后台服务各持有一个实例。
 */
class MslTracker {

    private var geoidSeparation = 0f      // N：GGA 字段11，= h − H
    private var hasGeoidSeparation = false
    private val nmeaListener = OnNmeaMessageListener { message, _ -> parse(message) }

    fun start(lm: LocationManager, executor: Executor) {
        hasGeoidSeparation = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            lm.addNmeaListener(executor, nmeaListener)
        } else {
            @Suppress("DEPRECATION")
            lm.addNmeaListener(nmeaListener)
        }
    }

    fun stop(lm: LocationManager) {
        lm.removeNmeaListener(nmeaListener)
    }

    /** 返回海拔（米）；拿不到返回 null。传入的 [location] 须 [Location.hasAltitude]。 */
    fun mslMeters(location: Location): Float? = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && location.hasMslAltitude() ->
            location.mslAltitudeMeters.toFloat()
        hasGeoidSeparation -> (location.altitude - geoidSeparation).toFloat()
        else -> null
    }

    /** 解析 NMEA GGA 字段 11（大地水准面差距 N），缓存供 h − N 推算。 */
    private fun parse(message: String?) {
        if (message == null) return
        val body = message.substringBefore('*')        // 去掉 *校验和
        if (!body.substringBefore(',').endsWith("GGA")) return  // 句首形如 $GPGGA / $GNGGA
        val fields = body.split(',')
        if (fields.size < 12) return
        val n = fields[11].toFloatOrNull() ?: return
        geoidSeparation = n
        hasGeoidSeparation = true
    }
}
