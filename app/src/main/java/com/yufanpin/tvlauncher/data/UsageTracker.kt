package com.yufanpin.tvlauncher.data

import android.content.Context
import com.yufanpin.tvlauncher.server.RootHelper
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 应用使用时长本地计时（兜底）。
 *
 * 背景：部分 Android 9 电视盒 ROM 在重启时会清空 /data/system/usagestats/，
 * 导致系统 UsageStatsManager 数据归零。仅依赖系统的方案会永久丢失历史。
 *
 * 机制：
 * - 前台服务每 30 秒采样一次当前前台应用，把时长累加到按日期存储的本地 JSON
 * - 系统数据正常时，UsageStatsStore 把系统值同步进来（取较大值，避免本地偏低）
 * - 系统数据被清时，UsageStatsStore 用本地累计兜底，历史不丢且继续增长
 *
 * 采样粒度 30 秒对电视场景（分钟级观看）足够，额外开销可忽略。
 */
object UsageTracker {

    private const val PREF = "usage_tracker_v1"
    private const val SAMPLE_MS = 30_000L
    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    /** 当前采样周期（毫秒），供外部按此值记时 */
    const val SAMPLE_INTERVAL_MS: Long = SAMPLE_MS

    private fun todayKey(): String = dayFmt.format(Date())

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** 读取指定日期的本地累计（包名 -> 毫秒） */
    fun readDay(context: Context, date: String): Map<String, Long> {
        val raw = prefs(context).getString("day_$date", null) ?: return emptyMap()
        return try {
            val o = JSONObject(raw)
            val out = mutableMapOf<String, Long>()
            o.keys().forEach { key -> out[key] = o.optLong(key, 0L) }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /** 写入指定日期的本地累计 */
    private fun writeDay(context: Context, date: String, data: Map<String, Long>) {
        try {
            val o = JSONObject()
            data.forEach { (k, v) -> o.put(k, v) }
            prefs(context).edit().putString("day_$date", o.toString()).apply()
        } catch (_: Exception) {}
    }

    /** 读取指定日期的小时分布（小时 0~23 -> 毫秒），用于"什么时间段观看" */
    fun readHours(context: Context, date: String): Map<Int, Long> {
        val raw = prefs(context).getString("hour_$date", null) ?: return emptyMap()
        return try {
            val o = JSONObject(raw)
            val out = mutableMapOf<Int, Long>()
            o.keys().forEach { key -> out[key.toIntOrNull() ?: 0] = o.optLong(key, 0L) }
            out
        } catch (_: Exception) { emptyMap() }
    }

    /** 写入指定日期的小时分布 */
    private fun writeHours(context: Context, date: String, data: Map<Int, Long>) {
        try {
            val o = JSONObject()
            data.forEach { (k, v) -> o.put(k.toString(), v) }
            prefs(context).edit().putString("hour_$date", o.toString()).apply()
        } catch (_: Exception) {}
    }

    /** 记录一个采样周期到小时桶（前台应用在观看，计入该小时） */
    fun addHour(context: Context, hour: Int, ms: Long) {
        if (ms <= 0L) return
        val h = hour.coerceIn(0, 23)
        val date = todayKey()
        val day = readHours(context, date).toMutableMap()
        day[h] = (day[h] ?: 0L) + ms
        writeHours(context, date, day)
    }

    /** 累加时长：系统数据同步进来或本地采样命中时调用 */
    fun add(context: Context, pkg: String, ms: Long) {
        if (pkg.isEmpty() || ms <= 0L) return
        if (pkg == "com.yufanpin.tvlauncher") return // 桌面自身不计入"看电视"
        val date = todayKey()
        val day = readDay(context, date).toMutableMap()
        day[pkg] = (day[pkg] ?: 0L) + ms
        writeDay(context, date, day)
    }

    /** 取某包的本地累计（用于与系统值取较大者） */
    fun get(context: Context, pkg: String, date: String): Long =
        readDay(context, date)[pkg] ?: 0L

    /** 覆盖式同步（系统值更大时），避免 add 造成重复累加 */
    fun syncMax(context: Context, pkg: String, date: String, ms: Long) {
        if (pkg.isEmpty() || ms <= 0L) return
        if (pkg == "com.yufanpin.tvlauncher") return
        val day = readDay(context, date).toMutableMap()
        if (ms > (day[pkg] ?: 0L)) {
            day[pkg] = ms
            writeDay(context, date, day)
        }
    }

    /** 读取当前前台应用包名（root 下解析 dumpsys，Android 9~12 通吃） */
    fun currentForeground(context: Context): String {
        if (!RootHelper.isRootAvailable()) return ""
        return try {
            val dumpsys = RootHelper.runRoot("dumpsys activity activities")
            // Android 9: mResumedActivity: ActivityRecord{... u0 com.foo/.Main t123}
            // Android 10+: topResumedActivity=ActivityRecord{... u0 com.foo/.Main t123}
            val line = dumpsys.lineSequence().firstOrNull {
                it.contains("mResumedActivity", true) || it.contains("topResumedActivity", true)
            } ?: return ""
            parsePkg(line)
        } catch (_: Exception) {
            ""
        }
    }

    /** 从 ActivityRecord 行解析包名 */
    private fun parsePkg(line: String): String {
        // 形如 "... u0 com.foo.bar/.Activity t12" 或 "... u0 com.foo.bar/com.foo.bar.MainActivity"
        val marker = Regex("""\bu\d+\s+([a-zA-Z0-9_.]+)/""")
        val m = marker.find(line) ?: return ""
        val pkg = m.groupValues[1]
        return if (pkg.contains('.') && !pkg.startsWith("android")) pkg else ""
    }

    /**
     * 采样一次：识别前台应用并累加一个周期。
     * 由 LocalServerService 的常驻线程每 30 秒调用。
     */
    fun sample(context: Context) {
        val pkg = currentForeground(context)
        if (pkg.isEmpty()) return
        add(context, pkg, SAMPLE_MS)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        addHour(context, hour, SAMPLE_MS)
    }

    /** 清理过期日期数据，避免无限增长（保留最近 30 天） */
    fun purgeOld(context: Context) {
        try {
            val cutoff = System.currentTimeMillis() - 30L * 24 * 60 * 60 * 1000
            val sp = prefs(context)
            val keys = sp.all.keys.filter { it.startsWith("day_") || it.startsWith("hour_") }
            keys.forEach { key ->
                val date = key.removePrefix("day_").removePrefix("hour_")
                try {
                    if (dayFmt.parse(date)?.time ?: 0L < cutoff) {
                        sp.edit().remove(key).apply()
                    }
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {}
    }
}
