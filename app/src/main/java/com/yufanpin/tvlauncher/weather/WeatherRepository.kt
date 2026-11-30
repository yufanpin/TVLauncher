package com.yufanpin.tvlauncher.weather

import com.yufanpin.tvlauncher.data.ConfigStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Weather(
    val temperature: String,
    val description: String,
    val city: String
)

object WeatherRepository {
    suspend fun fetch(): Weather = withContext(Dispatchers.IO) {
        val city = ConfigStore.weatherCity
        val lat = ConfigStore.weatherLat
        val lon = ConfigStore.weatherLon
        try {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,weather_code&timezone=auto"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"
            val data = JSONObject(conn.inputStream.bufferedReader().readText())
            conn.disconnect()
            val current = data.getJSONObject("current")
            val temp = current.getDouble("temperature_2m").toInt().toString()
            val wcode = current.getInt("weather_code")
            Weather("$temp°C", describe(wcode), city)
        } catch (e: Exception) {
            Weather("--°C", "天气暂不可用", city)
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
