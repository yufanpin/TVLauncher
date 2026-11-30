package com.yufanpin.tvlauncher

import android.app.Application
import com.yufanpin.tvlauncher.data.ConfigStore
import com.yufanpin.tvlauncher.server.RootHelper

class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ConfigStore.init(this)
        // 安装后若设备已 root，自动静默把自己设为默认桌面，无需用户手动选择
        Thread {
            try {
                if (ConfigStore.autoSetHome && RootHelper.isRootAvailable() && !RootHelper.isDefaultHome(this)) {
                    RootHelper.runRoot("cmd package set-home-activity $packageName/$packageName.MainActivity")
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true }.start()
    }
}
