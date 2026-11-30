package com.yufanpin.tvlauncher.data

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager

object AppRepository {
    fun listApps(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val result = mutableListOf<AppInfo>()
        val packages = pm.getInstalledPackages(0)
        for (pkg in packages) {
            val label = pkg.applicationInfo?.loadLabel(pm)?.toString() ?: pkg.packageName
            if (label.isBlank()) continue
            // 只保留有启动入口的应用（含只有 LEANBACK 入口的电视应用）
            if (launchIntentFor(context, pkg.packageName) == null) continue
            val isSystem = (pkg.applicationInfo?.flags?.and(ApplicationInfo.FLAG_SYSTEM) ?: 0) != 0
            result.add(AppInfo(pkg.packageName, label, isSystem))
        }
        // 按后台设置的顺序排列，未排序的按名称排
        val order = ConfigStore.appOrder
        return result.sortedWith(compareBy<AppInfo> { idx ->
            val i = order.indexOf(idx.packageName)
            if (i >= 0) i else Int.MAX_VALUE
        }.thenBy { it.label })
    }

    /** 后台管理用：列出全部应用，包含没有启动入口的系统服务/库 */
    fun listAllApps(context: Context): List<AppInfo> {
        val pm = context.packageManager
        val result = mutableListOf<AppInfo>()
        for (pkg in pm.getInstalledPackages(0)) {
            val label = pkg.applicationInfo?.loadLabel(pm)?.toString() ?: pkg.packageName
            if (label.isBlank()) continue
            val isSystem = (pkg.applicationInfo?.flags?.and(ApplicationInfo.FLAG_SYSTEM) ?: 0) != 0
            result.add(AppInfo(pkg.packageName, label, isSystem))
        }
        return result.sortedBy { it.label }
    }

    fun isLaunchable(context: Context, pkg: String): Boolean = launchIntentFor(context, pkg) != null

    /** 取启动入口：普通 LAUNCHER 优先，电视应用常只有 LEANBACK 入口 */
    fun launchIntentFor(context: Context, pkg: String): Intent? {
        val pm = context.packageManager
        try {
            pm.getLaunchIntentForPackage(pkg)?.let { return it }
            val probe = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                .setPackage(pkg)
            val list = pm.queryIntentActivities(probe, 0)
            if (list.isNotEmpty()) {
                val ai = list[0].activityInfo
                return Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER)
                    .setClassName(ai.packageName, ai.name)
            }
        } catch (_: Exception) {
        }
        return null
    }
}
