package com.yufanpin.tvlauncher.data

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 应用使用时长统计（基于系统 UsageStatsManager）。
 *
 * 为什么不自己埋点：用户按 Home 键、电话打断、从其他应用拉起等场景，
 * 只有系统统计能完整覆盖；自己埋点只能看到"从本桌面启动"的应用。
 *
 * 数据全部来自系统（系统自身持久化，进程被杀也不丢），
 * 本模块只做按天聚合与缓存，不自己累加秒数。
 *
 * 权限：PACKAGE_USAGE_STATS 是特殊权限，root 下通过 appops 自动授予；
 * 非 root 设备需用户在系统设置里手动授权，未授权时 isGranted() 返回 false。
 */
object UsageStatsStore {

    /** 某一天的时长 */
    data class DayPoint(val date: String, val ms: Long)

    /** 单个应用的使用统计 */
    data class AppUsage(
        val pkg: String,
        val label: String,
        val todayMs: Long,
        val weekMs: Long,
        val lastUsedAt: Long,
        /** 近 N 天逐日时长（按时间正序），供前端画曲线 */
        val daily: List<DayPoint>
    )

    data class Snapshot(
        val granted: Boolean,
        val days: Int,
        val totalTodayMs: Long,
        val totalWeekMs: Long,
        /** 全部应用合计的逐日时长，供画总曲线 */
        val totalDaily: List<DayPoint>,
        val items: List<AppUsage>,
        val updatedAt: Long
    )

    private val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    /** 是否已获得使用统计权限（AppOps MODE_ALLOWED） */
    fun isGranted(context: Context): Boolean {
        return try {
            val aom = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                aom.unsafeCheckOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            } else {
                @Suppress("DEPRECATION")
                aom.checkOpNoThrow(
                    AppOpsManager.OPSTR_GET_USAGE_STATS,
                    Process.myUid(),
                    context.packageName
                )
            }
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) {
            false
        }
    }

    /**
     * root 下自动授予自己 GET_USAGE_STATS 权限（幂等）。
     * 未 root 时不做任何事，由前端提示用户去系统设置手动开启。
     */
    fun ensurePermission(context: Context) {
        if (isGranted(context)) return
        if (!com.yufanpin.tvlauncher.server.RootHelper.isRootAvailable()) return
        try {
            com.yufanpin.tvlauncher.server.RootHelper.runRoot(
                "cmd appops set ${context.packageName} GET_USAGE_STATS allow"
            )
            android.util.Log.i("TVL", "GET_USAGE_STATS granted via appops")
        } catch (e: Exception) {
            android.util.Log.w("TVL", "appops grant failed: ${e.message}")
        }
    }

    /**
     * 查询近 days 天统计。返回按今日时长降序的应用列表 + 逐日序列。
     * INTERVAL_DAILY 返回的就是系统按天聚合好的条目，无需自己保存历史。
     */
    fun query(context: Context, days: Int = 7): Snapshot {
        val granted = isGranted(context)
        val dayList = recentDayKeys(days)
        val todayKey = dayFmt.format(Date())
        if (!granted) {
            return Snapshot(false, days, 0L, 0L, dayList.map { DayPoint(it, 0L) }, emptyList(), System.currentTimeMillis())
        }

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return Snapshot(false, days, 0L, 0L, dayList.map { DayPoint(it, 0L) }, emptyList(), System.currentTimeMillis())

        val cal = Calendar.getInstance()
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        cal.add(Calendar.DAY_OF_YEAR, -(days - 1))
        val startMs = cal.timeInMillis
        val endMs = System.currentTimeMillis()

        // pkg -> (日期 -> 毫秒)
        val byPkg = mutableMapOf<String, MutableMap<String, Long>>()
        val lastUsed = mutableMapOf<String, Long>()
        try {
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, startMs, endMs)
            for (s in stats) {
                val ms = s.totalTimeInForeground
                if (ms <= 0L) continue
                val pkg = s.packageName
                if (pkg.isNullOrEmpty()) continue
                val dateKey = dayFmt.format(Date(s.lastTimeStamp))
                if (dateKey !in dayList) continue
                val perDay = byPkg.getOrPut(pkg) { mutableMapOf() }
                perDay[dateKey] = (perDay[dateKey] ?: 0L) + ms
                val prev = lastUsed[pkg] ?: 0L
                if (s.lastTimeUsed > prev) lastUsed[pkg] = s.lastTimeUsed
            }
        } catch (e: Exception) {
            android.util.Log.w("TVL", "usage query failed: ${e.message}")
            return Snapshot(true, days, 0L, 0L, dayList.map { DayPoint(it, 0L) }, emptyList(), System.currentTimeMillis())
        }

        val pm = context.packageManager
        val items = byPkg.map { (pkg, perDay) ->
            val daily = dayList.map { d -> DayPoint(d, perDay[d] ?: 0L) }
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                pkg
            }
            AppUsage(
                pkg = pkg,
                label = label,
                todayMs = perDay[todayKey] ?: 0L,
                weekMs = perDay.values.sum(),
                lastUsedAt = lastUsed[pkg] ?: 0L,
                daily = daily
            )
        }.sortedByDescending { it.todayMs }

        // 合计曲线：把每个应用同一天的值相加
        val totalDaily = dayList.map { d ->
            DayPoint(d, items.fold(0L) { acc, app -> acc + (app.daily.firstOrNull { it.date == d }?.ms ?: 0L) })
        }
        val totalToday = totalDaily.firstOrNull { it.date == todayKey }?.ms ?: 0L
        val totalWeek = totalDaily.fold(0L) { acc, p -> acc + p.ms }

        return Snapshot(true, days, totalToday, totalWeek, totalDaily, items, System.currentTimeMillis())
    }

    /** 近 days 天的日期 key（yyyy-MM-dd），正序：最旧在前 */
    private fun recentDayKeys(days: Int): List<String> {
        val out = mutableListOf<String>()
        for (i in (days - 1) downTo 0) {
            val c = Calendar.getInstance()
            c.add(Calendar.DAY_OF_YEAR, -i)
            out.add(dayFmt.format(Date(c.time)))
        }
        return out
    }
}
