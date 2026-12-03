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
            // 已卸载但保留数据（pm uninstall -k）的包会残留在已安装列表里，
            // 必须排除，否则后台会列出并允许再次操作一个已经不存在的应用
            if (pkg.applicationInfo == null) continue
            val label = pkg.applicationInfo?.loadLabel(pm)?.toString() ?: pkg.packageName
            if (label.isBlank()) continue
            val isSystem = (pkg.applicationInfo?.flags?.and(ApplicationInfo.FLAG_SYSTEM) ?: 0) != 0
            result.add(AppInfo(pkg.packageName, label, isSystem))
        }
        return result.sortedBy { it.label }
    }

    fun isLaunchable(context: Context, pkg: String): Boolean = launchIntentFor(context, pkg) != null

    /**
     * 应用是否仍然真实安装着（不管是否被禁用）。
     * 用于区分"已卸载"（收藏位应移除）与"被禁用"（收藏位保留）两种情况。
     *
     * 判断依据：`pm uninstall -k` 会保留数据记录，getApplicationInfo 仍能查到该包，
     * 但它在 /data/app 下的安装目录已被删除。据此判断。
     */
    fun isInstalled(context: Context, pkg: String): Boolean {
        return try {
            val ai = context.packageManager.getApplicationInfo(pkg, 0)
            val src = ai.sourceDir
            !src.isNullOrEmpty() && java.io.File(src).exists()
        } catch (_: Exception) {
            false
        }
    }

    /**
     * 应用是否仍然"可用"：既没被卸载，也没有被 pm disable-user 禁用。
     * 被禁用的应用 getApplicationInfo 仍能查到、启动入口也可能查得到，
     * 必须单独判断 FLAG_DISABLED / FLAG_ENABLED，否则禁用后桌面仍会显示它。
     */
    fun isAvailable(context: Context, pkg: String): Boolean {
        val pm = context.packageManager
        return try {
            val ai = pm.getApplicationInfo(pkg, 0)
            // 禁用状态看 ApplicationInfo.enabled：
            // 0=默认(启用) 1=显式启用 2=显式禁用 3=禁用且隐藏 4=禁用但数据保留
            // 注意：不能用 flags 里的 FLAG_ENABLED 判断——本机 ROM 的 flags 并不含该位
            val enabled = ai.enabled
            val disabled = enabled == 2 || enabled == 3 || enabled == 4
            !disabled && launchIntentFor(context, pkg) != null
        } catch (_: Exception) {
            false
        }
    }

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
