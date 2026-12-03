package com.yufanpin.tvlauncher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.yufanpin.tvlauncher.server.RefreshBus

/**
 * 监听系统级应用安装/卸载/更新（包括 adb、应用商店等外部途径）。
 * 收到广播后通知桌面重建「全部应用」缓存与收藏位，
 * 避免面板里残留已卸载的应用，或新装应用迟迟不出现。
 *
 * 由 MainActivity 在前台时动态注册——Android 8+ 会拦截后台静态广播，
 * 而桌面不在前台时用户也看不到面板；桌面回到前台时 onResume() 会主动重建缓存。
 */
class PackageChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_PACKAGE_ADDED,
            Intent.ACTION_PACKAGE_REMOVED,
            Intent.ACTION_PACKAGE_REPLACED -> RefreshBus.emit()
        }
    }
}
