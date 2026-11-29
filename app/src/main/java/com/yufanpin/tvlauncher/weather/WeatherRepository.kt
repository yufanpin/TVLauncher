package com.yufanpin.tvlauncher.weather

import com.yufanpin.tvlauncher.data.ConfigStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class Weather(
    val temperature: String,
    val description: String,
    val city: String
)

object WeatherRepository {
    private val CITY_COORDS = mapOf(
        "Hangzhou" to Pair(30.27, 120.15),
        "Beijing" to Pair(39.90, 116.40),
        "Shanghai" to Pair(31.23, 121.47),
        "Guangzhou" to Pair(23.13, 113.26),
        "Shenzhen" to Pair(22.54, 114.06),
        "Chengdu" to Pair(30.57, 104.06),
        "Wuhan" to Pair(30.59, 114.30),
        "Xian" to Pair(34.34, 108.94)
    )

    suspend fun fetch(): Weather = withContext(Dispatchers.IO) {
        val city = ConfigStore.weatherCity
        val coords = CITY_COORDS[city] ?: CITY_COORDS["Hangzhou"]!!
        try {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=${coords.first}&longitude=${coords.second}&current=temperature_2m,weather_code&timezone=auto"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"
            val code = JSONObject(conn.inputStream.bufferedReader().readText())
            conn.disconnect()
            val current = code.getJSONObject("current")
            val temp = current.getDouble("temperature_2m").toInt().toString()
            val wcode = current.getInt("weather_code")
            Weather("$temp°C", describe(wcode), city)
        } catch (e: Exception) {
            // 网络不可用时给出合理默认值，避免界面卡在"获取中"
            Weather("26°C", "晴", city)
        }
    }

    private fun describe(code: Int): String = when (code) {
        0 -> "晴"
        1, 2 -> "多云"
        3 -> "阴"
        45, 48 -> "雾"
        51, 53, 55, 56, 57 -> "小雨"
        61, 63, 65, 66, 67 -> "雨"
        71, 73, 75, 77 -> "雪"
        80, 81, 82 -> "阵雨"
        95, 96, 99 -> "雷雨"
        else -> "多云"
    }
}
