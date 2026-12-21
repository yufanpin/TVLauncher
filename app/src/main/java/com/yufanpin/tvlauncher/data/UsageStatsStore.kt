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
 * 数据源双轨：
 * - 主：系统 UsageStatsManager（准确、覆盖 Home 键/电话打断等所有场景）
 * - 兜底：UsageTracker 本地 30 秒采样（Android 9 部分 ROM 重启会清空系统统计）
 * 查询时两源取较大值，系统被清后本地继续累计，历史不丢。
 *
 * 权限：PACKAGE_USAGE_STATS 是特殊权限，Manifest 已声明，root 下通过 appops 自动授予；
 * 非 root 设备需用户在系统设置里手动授权，未授权时自动用本地采样兜底。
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
        val updatedAt: Long,
        /** 每天 24 小时桶的观看时长（date 到 24 个值的列表），来自系统最细粒度统计，本地采样兜底 */
        val hoursByDate: Map<String, List<Long>> = emptyMap()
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

        // 系统不可用时立即用本地兜底（Android 9 部分 ROM 重启会清空系统统计）
        if (!granted) return localFallback(context, days, dayList)

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager
            ?: return localFallback(context, days, dayList)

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
        // 系统小时分布：date -> [h0..h23]
        val hoursFromSystem = mutableMapOf<String, MutableList<Long>>()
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
            // 小时桶：INTERVAL_BEST 返回系统最细粒度（通常含小时级条目），
            // 用 lastTimeUsed 定位小时（UsageStats 无公开的 beginTime getter）
            val hourly = usm.queryUsageStats(UsageStatsManager.INTERVAL_BEST, startMs, endMs)
            for (s in hourly) {
                val ms = s.totalTimeInForeground
                if (ms <= 0L) continue
                val calH = Calendar.getInstance().apply { timeInMillis = s.lastTimeUsed }
                val dateKey = dayFmt.format(calH.time)
                if (dateKey !in dayList) continue
                val arr = hoursFromSystem.getOrPut(dateKey) { MutableList(24) { 0L } }
                arr[calH.get(Calendar.HOUR_OF_DAY)] += ms
            }
        } catch (e: Exception) {
            android.util.Log.w("TVL", "usage query failed: ${e.message}")
            return localFallback(context, days, dayList)
        }

        val pm = context.packageManager
        val items = byPkg.map { (pkg, perDay) ->
            val daily = dayList.map { d ->
                // 系统值 与 本地采样值 取较大者：系统被清时本地兜底，本地偏低时系统为准
                DayPoint(d, maxOf(perDay[d] ?: 0L, UsageTracker.get(context, pkg, d)))
            }
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                pkg
            }
            AppUsage(
                pkg = pkg,
                label = label,
                todayMs = daily.firstOrNull { it.date == todayKey }?.ms ?: 0L,
                weekMs = daily.fold(0L) { acc, p -> acc + p.ms },
                lastUsedAt = lastUsed[pkg] ?: 0L,
                daily = daily
            )
        }.toMutableList()

        // 系统统计被清空但本地有记录：补入只有本地数据的应用
        val localToday = UsageTracker.readDay(context, todayKey)
        val knownPkgs = items.map { it.pkg }.toSet()
        localToday.forEach { (pkg, ms) ->
            if (pkg !in knownPkgs && ms > 0L) {
                val daily = dayList.map { d -> DayPoint(d, UsageTracker.get(context, pkg, d)) }
                val label = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (_: Exception) { pkg }
                items.add(AppUsage(pkg, label,
                    daily.firstOrNull { it.date == todayKey }?.ms ?: 0L,
                    daily.fold(0L) { acc, p -> acc + p.ms },
                    0L, daily))
            }
        }
        // 把系统值同步到本地（取较大），保证下次系统被清时历史仍在
        items.forEach { app ->
            app.daily.forEach { p -> UsageTracker.syncMax(context, app.pkg, p.date, p.ms) }
        }

        val sortedItems = items.sortedByDescending { it.todayMs }

        // 合计曲线：把每个应用同一天的值相加
        val totalDaily = dayList.map { d ->
            DayPoint(d, sortedItems.fold(0L) { acc, app -> acc + (app.daily.firstOrNull { it.date == d }?.ms ?: 0L) })
        }
        val totalToday = totalDaily.firstOrNull { it.date == todayKey }?.ms ?: 0L
        val totalWeek = totalDaily.fold(0L) { acc, p -> acc + p.ms }

        // 小时分布：系统值 与 本地采样值 取较大，两源互补
        val mergedHours = mutableMapOf<String, List<Long>>()
        dayList.forEach { d ->
            val local = UsageTracker.readHours(context, d)
            val sys = hoursFromSystem[d]
            val arr = MutableList(24) { h ->
                maxOf(sys?.get(h) ?: 0L, local[h] ?: 0L)
            }
            mergedHours[d] = arr
        }

        return Snapshot(true, days, totalToday, totalWeek, totalDaily, sortedItems,
            System.currentTimeMillis(), mergedHours)
    }

    /** 系统统计不可用时的本地兜底（Android 9 重启清空系统数据场景） */
    private fun localFallback(context: Context, days: Int, dayList: List<String>): Snapshot {
        val pm = context.packageManager
        val allPkgs = mutableSetOf<String>()
        dayList.forEach { d -> allPkgs.addAll(UsageTracker.readDay(context, d).keys) }
        val todayKey = dayList.lastOrNull() ?: dayFmt.format(Date())
        val items = allPkgs.map { pkg ->
            val daily = dayList.map { d -> DayPoint(d, UsageTracker.get(context, pkg, d)) }
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) { pkg }
            AppUsage(pkg, label,
                daily.firstOrNull { it.date == todayKey }?.ms ?: 0L,
                daily.fold(0L) { acc, p -> acc + p.ms },
                0L, daily)
        }.sortedByDescending { it.todayMs }
        val totalDaily = dayList.map { d ->
            DayPoint(d, items.fold(0L) { acc, app -> acc + (app.daily.firstOrNull { it.date == d }?.ms ?: 0L) })
        }
        val hoursLocal = mutableMapOf<String, List<Long>>()
        dayList.forEach { d ->
            val lm = UsageTracker.readHours(context, d)
            hoursLocal[d] = MutableList(24) { h -> lm[h] ?: 0L }
        }
        return Snapshot(true, days,
            totalDaily.firstOrNull { it.date == todayKey }?.ms ?: 0L,
            totalDaily.fold(0L) { acc, p -> acc + p.ms },
            totalDaily, items, System.currentTimeMillis(), hoursLocal)
    }

    /** 近 days 天的日期 key（yyyy-MM-dd），正序：最旧在前 */
    private fun recentDayKeys(days: Int): List<String> {
        val out = mutableListOf<String>()
        for (i in (days - 1) downTo 0) {
            val c = Calendar.getInstance()
            c.add(Calendar.DAY_OF_YEAR, -i)
            out.add(dayFmt.format(c.time))
        }
        return out
    }
}
