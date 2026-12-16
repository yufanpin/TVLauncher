package com.yufanpin.tvlauncher.server

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 日志流中心：全局只启动一个 logcat / dmesg 进程，多个订阅者（浏览器标签页）共享。
 *
 * 必要性：
 * - 每个订阅者独立起一个 logcat 的话，开 3 个标签页就是 3 个 logcat 进程，CPU 开销巨大
 * - 订阅者离开后必须回收进程，否则反复刷新页面会不断累积后台进程
 *
 * 机制：第一个订阅者到达时启动进程；最后一个订阅者离开时停止进程。
 */
object LogHub {

    private val sysSubs = CopyOnWriteArrayList<(String) -> Unit>()
    private val kernSubs = CopyOnWriteArrayList<(String) -> Unit>()
    private val sysRunning = AtomicBoolean(false)
    private val kernRunning = AtomicBoolean(false)

    @Volatile private var sysProc: Process? = null
    @Volatile private var kernProc: Process? = null
    @Volatile private var sysThread: Thread? = null
    @Volatile private var kernThread: Thread? = null

    /** 订阅系统日志，返回取消订阅函数 */
    fun subscribeSystem(onLine: (String) -> Unit): () -> Unit {
        sysSubs.add(onLine)
        startSystem()
        return {
            sysSubs.remove(onLine)
            if (sysSubs.isEmpty()) stopSystem()
        }
    }

    /** 订阅内核日志，返回取消订阅函数 */
    fun subscribeKernel(onLine: (String) -> Unit): () -> Unit {
        kernSubs.add(onLine)
        startKernel()
        return {
            kernSubs.remove(onLine)
            if (kernSubs.isEmpty()) stopKernel()
        }
    }

    private fun startSystem() {
        if (!sysRunning.compareAndSet(false, true)) return
        val t = Thread {
            var reader: BufferedReader? = null
            try {
                val proc = if (RootHelper.isRootAvailable()) {
                    Runtime.getRuntime().exec(arrayOf("su", "-c", "logcat -v threadtime"))
                } else {
                    Runtime.getRuntime().exec(arrayOf("logcat", "-v", "threadtime"))
                }
                sysProc = proc
                reader = BufferedReader(InputStreamReader(proc.inputStream, "UTF-8"))
                while (true) {
                    val l = reader.readLine()
                    if (l == null) break
                    // 单个订阅者异常不能影响其他人
                    sysSubs.forEach { sub ->
                        try {
                            sub(l)
                        } catch (e: Exception) {
                            // 单个订阅者异常不能影响其他订阅者
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { reader?.close() } catch (_: Exception) {}
                try { sysProc?.destroy() } catch (_: Exception) {}
                sysProc = null
                sysThread = null
                sysRunning.set(false)
            }
        }
        t.isDaemon = true
        t.name = "tvl-logcat"
        sysThread = t
        t.start()
    }

    private fun stopSystem() {
        try { sysProc?.destroy() } catch (_: Exception) {}
        try { sysThread?.interrupt() } catch (_: Exception) {}
        sysProc = null
        sysThread = null
        sysRunning.set(false)
    }

    private fun startKernel() {
        if (!kernRunning.compareAndSet(false, true)) return
        val t = Thread {
            var reader: BufferedReader? = null
            try {
                val proc = try {
                    Runtime.getRuntime().exec(arrayOf("su", "-c", "dmesg -w"))
                } catch (_: Exception) {
                    Runtime.getRuntime().exec(arrayOf("dmesg"))
                }
                kernProc = proc
                reader = BufferedReader(InputStreamReader(proc.inputStream, "UTF-8"))
                var count = 0
                while (true) {
                    val l = reader.readLine()
                    if (l == null) break
                    count++
                    kernSubs.forEach { sub ->
                        try {
                            sub(l)
                        } catch (e: Exception) {
                            // 单个订阅者异常不能影响其他订阅者
                        }
                    }
                }
                if (count == 0) {
                    val msg = "[内核日志为空：设备可能未授权 root，dmesg 不可读]"
                    kernSubs.forEach { s ->
                        try { s(msg) } catch (e: Exception) { }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { reader?.close() } catch (_: Exception) {}
                try { kernProc?.destroy() } catch (_: Exception) {}
                kernProc = null
                kernThread = null
                kernRunning.set(false)
            }
        }
        t.isDaemon = true
        t.name = "tvl-dmesg"
        kernThread = t
        t.start()
    }

    private fun stopKernel() {
        try { kernProc?.destroy() } catch (_: Exception) {}
        try { kernThread?.interrupt() } catch (_: Exception) {}
        kernProc = null
        kernThread = null
        kernRunning.set(false)
    }

    /** 停止所有日志流（服务停止时调用） */
    fun shutdown() {
        stopSystem()
        stopKernel()
        sysSubs.clear()
        kernSubs.clear()
    }

    /** 当前订阅者数量（诊断用） */
    fun subscriberCount(): Int = sysSubs.size + kernSubs.size
}
