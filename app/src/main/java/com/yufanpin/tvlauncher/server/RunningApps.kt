package com.yufanpin.tvlauncher.server

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 后台在线应用：有进程存活、但不显示在屏幕上的第三方应用。
 *
 * 判定口径（已拍板）：
 * - 有进程即算在线（宽松口径，符合"占着内存"的直觉）
 * - 只统计第三方应用（pm list packages -3），排除系统应用与本桌面自身
 * - 同一应用的多个进程（如 包名:remote）只算一个
 *
 * 限额：默认关闭。开启后在新应用进入前台时做 LRU 淘汰，
 * 带白名单、前台保护、5 分钟冷却，避免误杀正在使用的应用。
 */
object RunningApps {

    data class Online(
        val pkg: String,
        val label: String,
        val processes: Int
    )

    data class Snapshot(
        val count: Int,
        val limit: Int,
        val limitEnabled: Boolean,
        val items: List<Online>,
        val protected: List<String>,
        val updatedAt: Long
    )

    /** 前台应用包名（永不淘汰），由最近一次 detectFrontend() 更新 */
    @Volatile private var foregroundPkg: String = ""
    /** 上一次看到的"最新 lastTimeUsed"，用于检测是否有新应用进入前台 */
    @Volatile private var lastSeenUseTime: Long = 0L
    /** 上次淘汰时间，避免短时间内连续杀 */
    @Volatile private var lastEnforceAt: Long = 0L

    /** 第三方应用包名集合 */
    private fun thirdPartyPackages(): Set<String> {
        val out = RootHelper.runRoot("pm list packages -3")
        return out.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("package:") }
            .map { it.removePrefix("package:").trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    /** 进程名 → 包名（去掉 :suffix） */
    private fun processToPkg(name: String): String {
        val n = name.trim()
        if (n.isEmpty()) return ""
        return if (n.contains(':')) n.substringBefore(':') else n
    }

    /** 当前在线的第三方应用快照 */
    fun snapshot(context: Context): Snapshot {
        val third = thirdPartyPackages()
        val self = context.packageName
        val counts = mutableMapOf<String, Int>()

        val ps = RootHelper.runRoot("ps -A -o PID,USER,NAME")
        ps.lineSequence().forEach { line ->
            val parts = line.trim().split(Regex("\\s+"), limit = 3)
            if (parts.size < 3) return@forEach
            val name = parts[2]
            val pkg = processToPkg(name)
            if (pkg.isEmpty() || pkg == self) return@forEach
            if (pkg !in third) return@forEach
            counts[pkg] = (counts[pkg] ?: 0) + 1
        }

        val pm = context.packageManager
        val items = counts.map { (pkg, n) ->
            val label = try {
                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
            } catch (_: Exception) {
                pkg
            }
            Online(pkg, label, n)
        }.sortedBy { it.label.lowercase() }

        val cfg = com.yufanpin.tvlauncher.data.ConfigStore
        return Snapshot(
            count = items.size,
            limit = cfg.maxRunningApps,
            limitEnabled = cfg.runningLimitEnabled,
            items = items,
            protected = cfg.protectedApps.toList().sorted(),
            updatedAt = System.currentTimeMillis()
        )
    }

    /** 刷新"当前前台应用"及其使用时间；返回是否检测到新应用进入前台 */
    fun detectFrontend(context: Context): Boolean {
        val usage = com.yufanpin.tvlauncher.data.UsageStatsStore.query(context, 1)
        val recent = usage.items.maxByOrNull { it.lastUsedAt }
        val newest = recent?.lastUsedAt ?: 0L
        val changed = newest > lastSeenUseTime + 1_000L
        if (newest > lastSeenUseTime) {
            lastSeenUseTime = newest
            foregroundPkg = recent?.pkg ?: ""
        }
        return changed
    }

    /**
     * 超限淘汰：杀掉最久未使用的后台应用，直到数量降到上限。
     * 保护：白名单、当前前台应用、5 分钟内刚用过的、20 秒内重复触发。
     * @return 被杀掉的包名列表
     */
    fun enforceLimit(context: Context): List<String> {
        val cfg = com.yufanpin.tvlauncher.data.ConfigStore
        if (!cfg.runningLimitEnabled) return emptyList()
        val now = System.currentTimeMillis()
        if (now - lastEnforceAt < 20_000L) return emptyList()
        lastEnforceAt = now

        val snap = snapshot(context)
        if (snap.count <= snap.limit) return emptyList()

        val usage = com.yufanpin.tvlauncher.data.UsageStatsStore.query(context, 1)
        val useTime = usage.items.associate { it.pkg to it.lastUsedAt }
        val protected = cfg.protectedApps
        val candidate = snap.items
            .filter { it.pkg != foregroundPkg }
            .filter { it.pkg !in protected }
            .filter { now - (useTime[it.pkg] ?: 0L) > 5 * 60 * 1000L }   // 5 分钟冷却
            .sortedBy { useTime[it.pkg] ?: 0L }                              // 最久未用优先

        val killed = mutableListOf<String>()
        var remaining = snap.count
        for (app in candidate) {
            if (remaining <= snap.limit) break
            val out = RootHelper.runRoot("am force-stop ${shellQuote(app.pkg)}")
            if (!out.contains("Error", true) && !out.startsWith("执行失败")) {
                killed.add(app.pkg)
                remaining--
            }
        }
        if (killed.isNotEmpty()) {
            android.util.Log.i("TVL", "running limit enforced: killed ${killed.joinToString()}")
        }
        return killed
    }

    /** 手动杀某个后台应用 */
    fun kill(pkg: String): Pair<Boolean, String> {
        if (pkg.isEmpty() || !pkg.matches(Regex("[A-Za-z0-9_.]+"))) {
            return false to "包名不合法"
        }
        val out = RootHelper.runRoot("am force-stop ${shellQuote(pkg)}")
        val ok = !out.contains("Error", true) && !out.startsWith("执行失败")
        return ok to if (ok) "已停止 $pkg" else "停止失败：$out"
    }

    private fun shellQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    /** 序列化为接口响应 */
    fun toJson(s: Snapshot): JSONObject {
        val o = JSONObject()
        o.put("ok", true)
        o.put("count", s.count)
        o.put("limit", s.limit)
        o.put("limitEnabled", s.limitEnabled)
        o.put("protected", JSONArray(s.protected))
        o.put("updatedAt", s.updatedAt)
        val arr = JSONArray()
        s.items.forEach { a ->
            arr.put(JSONObject()
                .put("pkg", a.pkg)
                .put("label", a.label)
                .put("processes", a.processes))
        }
        o.put("items", arr)
        return o
    }
}
