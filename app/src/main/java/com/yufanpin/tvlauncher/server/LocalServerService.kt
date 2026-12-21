package com.yufanpin.tvlauncher.server

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.yufanpin.tvlauncher.MainActivity
import com.yufanpin.tvlauncher.R

class LocalServerService : Service() {
    private var server: LocalHttpServer? = null
    /** 服务常驻时监听包安装/卸载，实时清后台接口缓存（MainActivity 的监听只在前台有效） */
    private var packageReceiver: android.content.BroadcastReceiver? = null

    override fun onCreate() {
        super.onCreate()
        com.yufanpin.tvlauncher.data.ConfigStore.init(applicationContext)
        createChannel()
        server = LocalHttpServer(this)
        server?.start()
        startForeground(1, buildNotification())
        registerPackageReceiver()
        // 服务启动时清理上次残留的安装包（安装中断/进程被杀/旧版本遗留）
        // 用 60 秒阈值，避免误删刚上传、尚未入队的文件
        Thread {
            val (count, bytes) = InstallQueue.cleanupStaleApks(this, 60_000L)
            if (count > 0) {
                android.util.Log.i("TVL", "cleaned stale apk: $count files, ${bytes / 1024 / 1024}MB")
            }
        }.apply { isDaemon = true }.start()

        // 本地使用时长采样：每 30 秒记录一次当前前台应用。
        // 作为系统 UsageStats 的兜底——Android 9 部分 ROM 重启会清空系统统计，
        // 有这份本地累计后历史不丢且重启后仍能继续增长
        Thread {
            var lastPurge = 0L
            while (true) {
                try {
                    com.yufanpin.tvlauncher.data.UsageTracker.sample(this)
                    val now = System.currentTimeMillis()
                    if (now - lastPurge > 24 * 60 * 60 * 1000L) {
                        com.yufanpin.tvlauncher.data.UsageTracker.purgeOld(this)
                        lastPurge = now
                    }
                } catch (_: Exception) {}
                try { Thread.sleep(com.yufanpin.tvlauncher.data.UsageTracker.SAMPLE_INTERVAL_MS) }
                catch (_: Exception) { break }
            }
        }.apply { isDaemon = true; name = "tvl-usage-tracker" }.start()

        // 后台应用数量限制：权限/开关开启时，每 10 秒检测是否有新应用进入前台，
        // 有新应用且超过上限时做一次 LRU 淘汰（默认关闭，不杀任何进程）
        Thread {
            while (true) {
                try {
                    if (com.yufanpin.tvlauncher.data.ConfigStore.runningLimitEnabled) {
                        val changed = RunningApps.detectFrontend(this)
                        if (changed) RunningApps.enforceLimit(this)
                    }
                } catch (_: Exception) {}
                try { Thread.sleep(10_000) } catch (_: Exception) { break }
            }
        }.apply { isDaemon = true; name = "tvl-running-limit" }.start()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        unregisterPackageReceiver()
        server?.stop()
        super.onDestroy()
    }

    /** 监听系统包变化（含 adb/应用商店等外部途径），清掉 apps/running 缓存避免后台列表过时 */
    private fun registerPackageReceiver() {
        try {
            val r = object : android.content.BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    // 只关心本用户空间的包，系统更新等无关事件忽略
                    val changed = i.data?.schemeSpecificPart ?: return
                    if (changed == packageName) return
                    server?.invalidateAppCache()
                }
            }
            val f = android.content.IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED)
                addAction(Intent.ACTION_PACKAGE_REMOVED)
                addAction(Intent.ACTION_PACKAGE_REPLACED)
                addDataScheme("package")
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(r, f, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(r, f)
            }
            packageReceiver = r
        } catch (e: Exception) {
            android.util.Log.w("TVL", "register package receiver failed: ${e.message}")
        }
    }

    private fun unregisterPackageReceiver() {
        val r = packageReceiver ?: return
        packageReceiver = null
        try { unregisterReceiver(r) } catch (_: Exception) {}
    }

    private fun buildNotification(): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("客厅桌面后台服务")
            .setContentText("局域网管理后台运行中 · 端口 8080")
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL, "桌面服务", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    companion object {
        private const val CHANNEL = "launcher_service"
        fun start(context: Context) {
            val intent = Intent(context, LocalServerService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
