package com.yufanpin.tvlauncher

import android.app.Application
import com.yufanpin.tvlauncher.data.ConfigStore

class LauncherApp : Application() {
    override fun onCreate() {
        super.onCreate()
        ConfigStore.init(this)
    }
}
