package com.zsyhh.altimeter

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * 联网获取指定经纬度的海平面气压（QNH 近似值），用于校准“修正海压”。
 *
 * 数据源：Open-Meteo（https://open-meteo.com，免密钥）。其 `current.pressure_msl`
 * 即换算到平均海平面的气压（hPa），正是 QNH 所需。返回的是气象模型值，
 * 与机场实测 QNH 可能差几 hPa，对民用高度表足够。
 */
object QnhCalibration {

    /** 阻塞式网络请求，必须在后台线程调用；失败时抛出 [IOException]。 */
    @Throws(IOException::class)
    fun fetchSeaLevelPressureHpa(latitude: Double, longitude: Double): Float {
        // Double.toString 与 locale 无关（始终用 '.'），可直接拼进 URL
        val url = URL(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=$latitude&longitude=$longitude&current=pressure_msl"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
        }
        try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) throw IOException("HTTP $code")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val current = JSONObject(body).optJSONObject("current")
                ?: throw IOException("响应缺少 current 字段")
            if (!current.has("pressure_msl") || current.isNull("pressure_msl")) {
                throw IOException("响应缺少 pressure_msl 字段")
            }
            return current.getDouble("pressure_msl").toFloat()
        } finally {
            conn.disconnect()
        }
    }
}
