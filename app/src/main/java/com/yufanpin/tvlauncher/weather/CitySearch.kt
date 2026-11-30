package com.yufanpin.tvlauncher.weather

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object CitySearch {
    /**
     * 用 Nominatim 做中文地名检索，支持「江西会昌」「会昌」「Hangzhou」等任意城市。
     * 返回候选：name / region(省+市) / lat / lon。
     */
    fun search(query: String): JSONArray {
        val arr = JSONArray()
        val q = query.trim()
        if (q.isEmpty()) return arr
        try {
            val url = "https://nominatim.openstreetmap.org/search?q=" +
                    URLEncoder.encode(q, "UTF-8") +
                    "&format=json&limit=8&accept-language=zh"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.requestMethod = "GET"
            conn.setRequestProperty("User-Agent", "TVLauncher/1.0 (LAN admin)")
            val text = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            val results = JSONArray(text)
            val seen = mutableSetOf<String>()
            for (i in 0 until results.length()) {
                val item = results.getJSONObject(i)
                val lat = item.optDouble("lat", Double.NaN)
                val lon = item.optDouble("lon", Double.NaN)
                if (lat.isNaN() || lon.isNaN()) continue
                val display = item.optString("display_name", "")
                val parts = display.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                val name = parts.getOrNull(0) ?: continue
                val region = parts.drop(1).take(3).reversed().joinToString(" ")
                val key = "$name|$region"
                if (!seen.add(key)) continue
                val o = JSONObject()
                o.put("name", name)
                o.put("region", region)
                o.put("lat", lat)
                o.put("lon", lon)
                arr.put(o)
            }
        } catch (_: Exception) {}
        return arr
    }
}
