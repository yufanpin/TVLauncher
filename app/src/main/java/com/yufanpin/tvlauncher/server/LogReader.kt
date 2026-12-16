package com.yufanpin.tvlauncher.server

import java.io.BufferedReader
import java.io.InputStreamReader

/**
 * 系统日志 = logcat；内核日志 = dmesg（多数设备需 root，失败则回退读取 /proc/kmsg 或给出提示）。
 * 每个订阅者启动一条独立进程流，避免相互影响。
 *
 * 停止机制：客户端断开后必须调用 stop() 终止进程与线程，
 * 否则每次刷新页面都会留下一个 logcat/dmesg 进程持续占用 CPU。
 */
object LogReader {

    /** 可停止的日志流：持有线程与进程引用，供调用方在连接断开时终止 */
    class Stream(private val thread: Thread, private val proc: Process?) {
        fun stop() {
            try { proc?.destroy() } catch (_: Exception) {}
            try { thread.interrupt() } catch (_: Exception) {}
        }
    }

    fun startSystem(onLine: (String) -> Unit, onEnd: () -> Unit): Stream {
        var proc: Process? = null
        val t = Thread {
            var reader: BufferedReader? = null
            try {
                // root 下 logcat 可读全部应用日志；否则只能读本应用可见内容
                proc = if (RootHelper.isRootAvailable()) {
                    Runtime.getRuntime().exec(arrayOf("su", "-c", "logcat -v threadtime"))
                } else {
                    Runtime.getRuntime().exec(arrayOf("logcat", "-v", "threadtime"))
                }
                reader = BufferedReader(InputStreamReader(proc!!.inputStream, "UTF-8"))
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    onLine(line!!)
                }
            } catch (e: Exception) {
                onLine("[logcat 读取失败] ${e.message}")
            } finally {
                try { reader?.close() } catch (_: Exception) {}
                try { proc?.destroy() } catch (_: Exception) {}
                onEnd()
            }
        }
        t.isDaemon = true
        t.start()
        return Stream(t, proc)
    }

    fun startKernel(onLine: (String) -> Unit, onEnd: () -> Unit): Stream {
        var proc: Process? = null
        val t = Thread {
            var reader: BufferedReader? = null
            try {
                // 优先 su -c dmesg -w（实时内核环形缓冲），普通权限多数设备不可用
                proc = try {
                    Runtime.getRuntime().exec(arrayOf("su", "-c", "dmesg -w"))
                } catch (e: Exception) {
                    Runtime.getRuntime().exec(arrayOf("dmesg"))
                }
                reader = BufferedReader(InputStreamReader(proc!!.inputStream, "UTF-8"))
                var line: String?
                var count = 0
                while (reader.readLine().also { line = it } != null) {
                    onLine(line!!)
                    count++
                }
                if (count == 0) {
                    onLine("[内核日志为空：设备可能未授权 root，dmesg 不可读]")
                }
            } catch (e: Exception) {
                onLine("[内核日志不可用：需 root 权限读取 dmesg /proc/kmsg] ${e.message}")
            } finally {
                try { reader?.close() } catch (_: Exception) {}
                try { proc?.destroy() } catch (_: Exception) {}
                onEnd()
            }
        }
        t.isDaemon = true
        t.start()
        return Stream(t, proc)
    }
}
