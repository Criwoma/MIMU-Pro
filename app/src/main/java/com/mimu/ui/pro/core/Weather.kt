package com.mimu.ui.pro.core

import android.content.Context
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * Weather —— 天气卡片（免费、无 key、无隐私上传）。
 *
 * 两步：
 *   ① https://ipapi.co/json/   → 按出口 IP 拿城市 + 经纬度（不用定位权限）
 *   ② https://api.open-meteo.com/v1/forecast → 当前温度、今日高低温、日出日落
 *
 * ★ 为什么不用定位：
 *   这台表没有 GMS 定位服务，网络定位在国内也基本不可用；
 *   按 IP 定位精度到城市级，对「今天要不要带伞」完全够用，还省一个权限。
 *
 * ★ 缓存 30 分钟：手表小电池，不做无意义轮询；下拉刷新（再点一次）可强制更新。
 */
object Weather {

    data class W(
        val city: String,
        val temp: Int,
        val hi: Int,
        val lo: Int,
        val code: Int,
        val sunrise: String,
        val sunset: String,
        val at: Long = System.currentTimeMillis()
    )

    private const val PREF = "weather"
    private const val KEY = "cache"
    private const val FRESH_MS = 30 * 60 * 1000L

    /** 读缓存（超过 30 分钟仍返回，只是标记旧数据由界面决定是否刷新）。 */
    fun cached(c: Context): W? = try {
        val s = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
        if (s == null) null else {
            val o = JSONObject(s)
            W(
                o.getString("city"), o.getInt("temp"), o.getInt("hi"), o.getInt("lo"),
                o.getInt("code"), o.getString("sunrise"), o.getString("sunset"), o.getLong("at")
            )
        }
    } catch (_: Throwable) {
        null
    }

    fun isFresh(w: W?): Boolean = w != null && System.currentTimeMillis() - w.at < FRESH_MS

    /** 后台刷新一次；回调在主线程之外，调用方自己 post。 */
    fun refresh(c: Context, onDone: (W?) -> Unit) {
        Thread({
            var out: W? = null
            try {
                out = fetch()?.also { w ->
                    val o = JSONObject()
                        .put("city", w.city).put("temp", w.temp).put("hi", w.hi).put("lo", w.lo)
                        .put("code", w.code).put("sunrise", w.sunrise)
                        .put("sunset", w.sunset).put("at", w.at)
                    c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                        .putString(KEY, o.toString()).apply()
                }
            } catch (_: Throwable) {
            }
            try {
                onDone(out)
            } catch (_: Throwable) {
            }
        }, "mimu-weather").start()
    }

    private fun fetch(): W? {
        val ip = JSONObject(get("https://ipapi.co/json/") ?: return null)
        val city = ip.optString("city", "未知")
        val lat = ip.optDouble("latitude", Double.NaN)
        val lon = ip.optDouble("longitude", Double.NaN)
        if (lat.isNaN() || lon.isNaN()) return null

        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code" +
                "&daily=temperature_2m_max,temperature_2m_min,sunrise,sunset" +
                "&timezone=auto&forecast_days=1"
        val o = JSONObject(get(url) ?: return null)

        val cur = o.getJSONObject("current")
        val daily = o.getJSONObject("daily")
        fun firstDouble(k: String): Double =
            daily.optJSONArray(k)?.optDouble(0, 0.0) ?: 0.0
        fun firstStr(k: String): String =
            daily.optJSONArray(k)?.optString(0, "")?.takeLast(5) ?: ""

        return W(
            city = city,
            temp = Math.round(cur.optDouble("temperature_2m", 0.0)).toInt(),
            hi = Math.round(firstDouble("temperature_2m_max")).toInt(),
            lo = Math.round(firstDouble("temperature_2m_min")).toInt(),
            code = cur.optInt("weather_code", 0),
            sunrise = firstStr("sunrise"),
            sunset = firstStr("sunset")
        )
    }

    private fun get(u: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(u).openConnection() as HttpURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                requestMethod = "GET"
                setRequestProperty("User-Agent", "MIMUPro/2.0")
            }
            if (conn.responseCode !in 200..299) return null
            BufferedReader(InputStreamReader(conn.inputStream)).use { r ->
                r.lineSequence().joinToString("")
            }
        } catch (_: Throwable) {
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {
            }
        }
    }

    /** WMO 天气代码 → 中文短描述 + 图标字符。 */
    fun desc(code: Int): Pair<String, String> = when (code) {
        0 -> "晴" to "☀"
        1 -> "晴间多云" to "🌤"
        2 -> "多云" to "⛅"
        3 -> "阴" to "☁"
        45, 48 -> "雾" to "🌫"
        in 51..57 -> "毛毛雨" to "🌦"
        in 61..65 -> "雨" to "🌧"
        in 66..67 -> "冻雨" to "🌧"
        in 71..77 -> "雪" to "❄"
        in 80..82 -> "阵雨" to "🌦"
        in 85..86 -> "阵雪" to "❄"
        in 95..99 -> "雷阵雨" to "⛈"
        else -> "—" to "·"
    }
}
