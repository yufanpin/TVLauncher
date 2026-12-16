package com.yufanpin.tvlauncher

import android.app.Application
import com.yufanpin.tvlauncher.data.ConfigStore
import com.yufanpin.tvlauncher.server.RootHelper

class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ConfigStore.init(this)
        // 使用统计权限：root 下自动授予自己 GET_USAGE_STATS，
        // 非 root 时由后台页面提示用户去系统设置开启
        Thread {
            try { com.yufanpin.tvlauncher.data.UsageStatsStore.ensurePermission(this) }
            catch (_: Exception) {}
        }.apply { isDaemon = true }.start()
        // 安装后若设备已 root，自动静默把自己设为默认桌面，无需用户手动选择
        Thread {
            try {
                if (ConfigStore.autoSetHome && RootHelper.isRootAvailable() && !RootHelper.isDefaultHome(this)) {
                    RootHelper.runRoot("cmd package set-home-activity $packageName/$packageName.MainActivity")
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true }.start()
        // 注意：不再替换系统壁纸。桌面背景由主题 windowBackground 提供，
        // 开机过渡时 SystemUI 显示用户自己的系统壁纸，桌面窗口起来后显示本应用壁纸。
        // 历史版本曾调用 WallpaperManager.setBitmap 覆盖系统壁纸，已移除：
        // 系统壁纸的裁剪策略（viewport 缩放）与 windowBackground 的 FIT_CENTER 不同，
        // 非 16:9 屏幕上会导致过渡错位，且覆盖用户壁纸本身也不合适。
    }
}
