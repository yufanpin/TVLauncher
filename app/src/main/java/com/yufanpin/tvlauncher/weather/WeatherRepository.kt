package com.yufanpin.tvlauncher.weather

import com.yufanpin.tvlauncher.data.ConfigStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class Weather(
    val temperature: String,
    val description: String,
    val city: String
)

/** 单日预报：date 为完整日期 yyyy-MM-dd（用于按日期匹配缓存），其余为展示字段 */
data class DailyWeather(
    val date: String,
    val dateLabel: String,
    val weekday: String,
    val description: String,
    val max: Int,
    val min: Int
)

data class WeatherBundle(
    val current: Weather,
    val daily: List<DailyWeather>,
    /** 本次请求是否成功；false 表示网络不可达或服务异常，调用方据此决定重试节奏 */
    val success: Boolean = true,
    /** 数据获取的纪元毫秒（仅缓存快照有值），用于判断缓存年龄 */
    val cachedAt: Long = 0L
)

object WeatherRepository {

    suspend fun fetch(): Weather = fetchBundle().current

    /**
     * 最近一次成功获取的天气快照（本地缓存）。
     * 开机时网络尚未就绪，直接从这里秒显上一次的天气，避免"进桌面看不到天气"。
     * 请求成功后会覆盖更新。
     */
    fun loadCached(): WeatherBundle? = try {
        val raw = ConfigStore.weatherCache
        if (raw.isBlank()) null else {
            val cached = parseCached(raw)
            // 城市已切换时旧缓存不可用，避免秒显错误城市的数据
            if (cached != null && cached.current.city == ConfigStore.weatherCity) cached else null
        }
    } catch (_: Exception) {
        null
    }

    /**
     * 从 15 天缓存中取出「今天及未来」的条目，并重新计算星期标签。
     * 一周不开机后，缓存里原本的第 8 天恰好是今天——按日期匹配即可正确显示，
     * 不会让日期与星期错位。找不到匹配条目时返回空列表。
     */
    fun upcomingFrom(cache: WeatherBundle, limit: Int = 5): List<DailyWeather> {
        val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        return cache.daily
            .filter { it.date >= today }   // yyyy-MM-dd 字典序即时间序
            .take(limit)
            .mapIndexed { i, d ->
                d.copy(weekday = if (i == 0) "今天" else weekdayOf(d.date, i))
            }
    }

    fun saveCached(bundle: WeatherBundle) {
        if (!bundle.success) return
        try {
            // 城市变了说明是新的请求结果，清掉单飞缓存，避免下一轮复用旧城市数据
            val cached = lastFetch
            if (cached != null && cached.current.city != bundle.current.city) {
                synchronized(fetchLock) { lastFetch = null; lastFetchAt = 0L }
            }
            val o = JSONObject().apply {
                put("temp", bundle.current.temperature)
                put("desc", bundle.current.description)
                put("city", bundle.current.city)
                put("time", System.currentTimeMillis())
                put("daily", JSONArray().apply {
                    bundle.daily.forEach { d ->
                        put(JSONObject().apply {
                            put("date", d.date)
                            put("label", d.dateLabel); put("weekday", d.weekday)
                            put("desc", d.description); put("max", d.max); put("min", d.min)
                        })
                    }
                })
            }
            ConfigStore.weatherCache = o.toString()
        } catch (_: Exception) {}
    }

    private fun parseCached(raw: String): WeatherBundle? {
        val o = JSONObject(raw)
        val dailyArray = o.optJSONArray("daily")
        val daily = mutableListOf<DailyWeather>()
        if (dailyArray != null) {
            for (i in 0 until dailyArray.length()) {
                val d = dailyArray.optJSONObject(i) ?: continue
                val date = d.optString("date")
                if (date.isBlank()) continue
                daily.add(DailyWeather(
                    date, d.optString("label"), d.optString("weekday"), d.optString("desc"),
                    d.optInt("max"), d.optInt("min")
                ))
            }
        }
        return WeatherBundle(
            Weather(o.optString("temp"), o.optString("desc"), o.optString("city")),
            daily,
            success = true,
            cachedAt = o.optLong("time", 0L)
        )
    }

    /**
     * 单飞（single-flight）锁与最近结果。
     * 切城市时后台前端会短时间轮询 /api/weather，若每次都真的请求外网，
     * 一次切城市可能打出十几个并发请求（每个最长阻塞 16 秒）。
     * 这里让窗口期内的并发请求复用同一份结果。
     */
    private val fetchLock = Any()
    @Volatile private var lastFetch: WeatherBundle? = null
    @Volatile private var lastFetchAt = 0L
    /** 单飞结果对应的城市，切换城市时必须失效，否则 Web/桌面会拿到旧城市数据 */
    @Volatile private var lastFetchKey = ""

    /** 当前请求签名：城市 + 坐标。任一变化都代表目标变了 */
    private fun currentKey(): String =
        "${ConfigStore.weatherCity}|${ConfigStore.weatherLat}|${ConfigStore.weatherLon}"

    suspend fun fetchBundle(): WeatherBundle = withContext(Dispatchers.IO) {
        val key = currentKey()
        // 快路径：窗口期内、且仍是同一城市才复用。
        // 关键：必须校验 key，否则切城市后 5 秒内会复用旧城市结果，
        // 导致 Web 和桌面都显示旧数据（不同步）
        val recent = lastFetch
        if (recent != null && lastFetchKey == key &&
            System.currentTimeMillis() - lastFetchAt < 5_000L) return@withContext recent
        synchronized(fetchLock) {
            val again = lastFetch
            if (again != null && lastFetchKey == key &&
                System.currentTimeMillis() - lastFetchAt < 5_000L) {
                again
            } else {
                val result = doFetch()
                lastFetch = result
                lastFetchKey = key
                lastFetchAt = System.currentTimeMillis()
                result
            }
        }
    }

    private fun doFetch(): WeatherBundle {
        val city = ConfigStore.weatherCity
        val lat = ConfigStore.weatherLat
        val lon = ConfigStore.weatherLon
        try {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
                "&current=temperature_2m,weather_code" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min" +
                "&forecast_days=15&timezone=auto"
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.requestMethod = "GET"
            val data = JSONObject(conn.inputStream.bufferedReader().readText())
            conn.disconnect()
            val current = data.getJSONObject("current")
            val temp = current.getDouble("temperature_2m").toInt().toString()
            val wcode = current.getInt("weather_code")
            val weather = Weather("$temp°C", describe(wcode), city)
            return WeatherBundle(weather, parseDaily(data.optJSONObject("daily")))
        } catch (e: Exception) {
            // 记录失败原因，便于排查（此前异常被完全吞掉，线上无法定位）
            android.util.Log.w("TVL", "weather fetch failed: ${e.javaClass.simpleName}: ${e.message}")
            return WeatherBundle(Weather("--°C", "天气暂不可用", city), emptyList(), success = false)
        }
    }

    private fun parseDaily(daily: JSONObject?): List<DailyWeather> {
        if (daily == null) return emptyList()
        val dates: JSONArray = daily.optJSONArray("time") ?: return emptyList()
        val codes: JSONArray = daily.optJSONArray("weather_code") ?: return emptyList()
        val maxs: JSONArray = daily.optJSONArray("temperature_2m_max") ?: return emptyList()
        val mins: JSONArray = daily.optJSONArray("temperature_2m_min") ?: return emptyList()
        val n = minOf(dates.length(), codes.length(), maxs.length(), mins.length())
        val out = mutableListOf<DailyWeather>()
        for (i in 0 until n) {
            val date = dates.optString(i, "")
            if (date.isEmpty()) continue
            out.add(
                DailyWeather(
                    date = date,
                    dateLabel = date.drop(5).replace("-", "/"),
                    weekday = weekdayOf(date, i),
                    description = describe(codes.optInt(i, 0)),
                    max = maxs.optDouble(i, 0.0).toInt(),
                    min = mins.optDouble(i, 0.0).toInt()
                )
            )
        }
        return out
    }

    private val WEEK = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

    private fun weekdayOf(date: String, index: Int): String {
        if (index == 0) return "今天"
        return try {
            val d = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(date)
            if (d == null) "" else {
                val c = java.util.Calendar.getInstance()
                c.time = d
                WEEK[c.get(java.util.Calendar.DAY_OF_WEEK) - 1]
            }
        } catch (e: Exception) {
            ""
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
        85, 86 -> "阵雪"
        95, 96, 99 -> "雷雨"
        else -> "多云"
    }
}
