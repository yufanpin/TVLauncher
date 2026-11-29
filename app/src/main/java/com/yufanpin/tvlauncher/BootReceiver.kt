package com.yufanpin.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yufanpin.tvlauncher.server.LocalServerService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == "android.intent.action.LOCKED_BOOT_COMPLETED") {
            LocalServerService.start(context)
        }
    }
}
