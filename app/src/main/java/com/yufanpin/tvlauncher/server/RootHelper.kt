package com.yufanpin.tvlauncher.server

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo

/**
 * 通过 su 提权执行系统级操作。
 * 仅在已 root 的设备（如 MuMu 模拟器）上可用；未 root 时所有调用安全降级为普通权限行为。
 */
object RootHelper {

    fun isRootAvailable(): Boolean = try {
        val p = Runtime.getRuntime().exec(arrayOf("su", "-c", "id -u"))
        val out = p.inputStream.bufferedReader().use { it.readLine() }?.trim()
        p.waitFor()
        out == "0"
    } catch (e: Exception) {
        false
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
        val dangerous = arrayOf(
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.READ_CONTACTS",
            "android.permission.CALL_PHONE",
            "android.permission.ACCESS_FINE_LOCATION",
            "android.permission.CAMERA",
            "android.permission.RECORD_AUDIO",
            "android.permission.POST_NOTIFICATIONS"
        )
        val cmds = mutableListOf<String>()
        dangerous.forEach { cmds.add("pm grant $pkg $it") }
        cmds.add("appops set $pkg READ_LOGS allow")
        cmds.add("appops set $pkg GET_USAGE_STATS allow")
        cmds.add("appops set $pkg SYSTEM_ALERT_WINDOW allow")
        val out = runRoot(cmds.joinToString("; "))
        return "已执行 root 授权与 appops 设置：$out"
    }
}
