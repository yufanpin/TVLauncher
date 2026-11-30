package com.yufanpin.tvlauncher.data

import android.content.Context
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
            // 只保留有启动入口的应用，过滤掉系统服务/库（它们没有可点击的图标）
            if (pm.getLaunchIntentForPackage(pkg.packageName) == null) continue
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

    fun isLaunchable(context: Context, pkg: String): Boolean {
        return try {
            context.packageManager.getLaunchIntentForPackage(pkg) != null
        } catch (e: Exception) {
            false
        }
    }
}
