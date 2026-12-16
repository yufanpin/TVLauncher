package com.yufanpin.tvlauncher

import android.app.Application
import android.app.WallpaperManager
import android.graphics.BitmapFactory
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
        syncSystemWallpaper()
    }

    /**
     * 把系统壁纸同步成本应用的桌面壁纸（仅首次执行一次）。
     * 开机时 SystemUI 会先绘制系统静态壁纸，桌面窗口起来前会露出一瞬；
     * 本应用不设置系统壁纸的话，那里残留的是旧桌面的壁纸——即"开机闪现旧桌面壁纸"。
     * 同步后系统壁纸与桌面背景为同一张图，开机过渡无缝。
     */
    private fun syncSystemWallpaper() {
        if (ConfigStore.systemWallpaperSynced) return
        Thread {
            try {
                val bmp = BitmapFactory.decodeResource(resources, R.drawable.wallpaper) ?: return@Thread
                val wm = WallpaperManager.getInstance(this)
                // 显式给出裁剪区（整张壁纸），确保系统壁纸按屏幕原样渲染，
                // 与桌面内绘制的背景完全一致，开机过渡无缝
                wm.setBitmap(
                    bmp,
                    android.graphics.Rect(0, 0, bmp.width, bmp.height),
                    true,
                    WallpaperManager.FLAG_SYSTEM
                )
                bmp.recycle()
                ConfigStore.systemWallpaperSynced = true
            } catch (_: Exception) {}
        }.apply { isDaemon = true }.start()
    }
}
