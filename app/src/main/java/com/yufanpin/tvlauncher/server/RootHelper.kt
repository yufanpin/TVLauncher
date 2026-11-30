package com.yufanpin.tvlauncher.server

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo

/**
 * 通过 su 提权执行系统级操作。
 * 仅在已 root 的设备（如 MuMu 模拟器）上可用；未 root 时所有调用安全降级为普通权限行为。
 */
object RootHelper {

    @Volatile private var rootCache = false
    @Volatile private var rootCheckedAt = 0L

    /** 30 秒内复用结果，避免目录浏览等高频调用反复起 su 进程 */
    fun isRootAvailable(): Boolean {
        val now = System.currentTimeMillis()
        if (rootCheckedAt != 0L && now - rootCheckedAt < 30_000L) return rootCache
        val r = try {
            val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id -u"))
            val out = p.inputStream.bufferedReader().use { it.readLine() }?.trim()
            p.waitFor()
            out == "0"
        } catch (e: Exception) {
            false
        }
        rootCache = r
        rootCheckedAt = now
        return r
    }

    fun runRoot(command: String): String = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
        val out = p.inputStream.bufferedReader().use { it.readText() }.trim()
        val err = p.errorStream.bufferedReader().use { it.readText() }.trim()
        p.waitFor()
        when {
            out.isNotEmpty() -> out
            err.isNotEmpty() -> err
            else -> "执行完成（无输出）"
        }
    } catch (e: Exception) {
        "执行失败：${e.message}"
    }

    fun isDefaultHome(context: Context): Boolean {
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        return context.packageManager.resolveActivity(i, 0)?.activityInfo?.packageName == context.packageName
    }

    fun isSystemApp(context: Context): Boolean =
        context.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0

    fun grantAll(context: Context): String {
        val pkg = context.packageName
        // 只授予 Manifest 中实际声明过的权限，否则 pm grant 会抛 SecurityException
        val declared = context.packageManager
            .getPackageInfo(pkg, android.content.pm.PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.toSet() ?: emptySet()
        val runtimePerms = arrayOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.READ_CONTACTS",
            "android.permission.CALL_PHONE",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.ACCESS_COARSE_LOCATION",
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.POST_NOTIFICATIONS"
        )
        var ok = 0
        var fail = 0
        runtimePerms.filter { declared.contains(it) }.forEach { perm ->
            val out = runRoot("pm grant $pkg $perm")
            if (out.contains("Exception", true) || out.contains("Unknown", true)) fail++ else ok++
        }
        return "授权完成：成功 $ok 项，跳过/失败 $fail 项（仅授予已声明权限）"
    }
}
