package com.yufanpin.tvlauncher.server

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Web 后台终端：执行 shell 命令并捕获 stdout/stderr。
 * - 必须设备已 root（走 su），否则拒绝执行
 * - 带超时（默认 10 秒），超时后销毁进程，避免命令挂死拖垮后台服务
 * - 合并 stdout 与 stderr 按产生顺序输出，接近真实终端体验
 */
object ShellRunner {

    data class Result(
        val output: String,
        val exitCode: Int,
        val timedOut: Boolean = false,
        val denied: Boolean = false
    )

    /** 危险的阻塞/交互命令直接拒绝，避免永久挂起或需要 TTY */
    private val BLOCKED = listOf(
        "su", "sh", "bash", "vim", "vi", "nano", "top", "cat", "tail -f", "less", "more", "reboot"
    )

    fun execute(command: String, timeoutMs: Long = 10_000L): Result {
        val cmd = command.trim()
        if (cmd.isEmpty()) return Result("（空命令）", 0)

        // 内置 help，不进 shell
        if (cmd == "help") {
            return Result("""
客厅桌面终端 · 可用命令示例：
  pm list packages -3            列出第三方应用
  pm path <包名>                  查看 APK 路径
  dumpsys activity activities | grep mResumed  查看前台 Activity
  getprop ro.build.version.release  Android 版本
  df -h                            存储占用
  ps -A | grep tvlauncher          相关进程
  input keyevent KEYCODE_HOME      模拟按键
提示：支持管道 | 与复合命令；单条超时 10 秒；sh/vim/top/reboot 等被禁止。
            """.trimIndent(), 0)
        }

        if (!RootHelper.isRootAvailable()) {
            return Result("未获取到 root 权限，终端不可用。请先在「系统权限」获取 root。", -1, denied = true)
        }

        // 纯 "cat" / "tail -f" 等会等待输入，单独执行无意义；带参数的 cat 允许
        val head = cmd.substringBefore(' ').substringAfterLast('/')
        if (head in listOf("sh", "bash", "vim", "vi", "nano", "top", "less", "more") ||
            cmd == "su" || cmd == "reboot" || cmd.startsWith("tail -f")) {
            return Result("命令「$head」为交互式/危险命令，已拒绝执行。", -1, denied = true)
        }

        return try {
            // 用 su -c 执行整条命令，支持管道和复合命令
            val process = Runtime.getRuntime().exec(arrayOf("su", "-c", cmd))
            val out = StringBuilder()
            // 合并输出流：同时读 stdout 和 stderr，避免缓冲区写满导致进程阻塞
            val stdout = Thread {
                try {
                    BufferedReader(InputStreamReader(process.inputStream)).use { r ->
                        var line: String?
                        while (r.readLine().also { line = it } != null) {
                            synchronized(out) { out.append(line).append('\n') }
                        }
                    }
                } catch (_: Exception) {}
            }
            val stderr = Thread {
                try {
                    BufferedReader(InputStreamReader(process.errorStream)).use { r ->
                        var line: String?
                        while (r.readLine().also { line = it } != null) {
                            synchronized(out) { out.append("[err] ").append(line).append('\n') }
                        }
                    }
                } catch (_: Exception) {}
            }
            stdout.start(); stderr.start()

            val finished = try {
                process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            } catch (_: Exception) { false }
            val timedOut = !finished
            if (timedOut) {
                process.destroyForcibly()
                synchronized(out) { out.append("\n[命令超时，已终止（${timeoutMs / 1000}s）]") }
            }
            // 等待读线程收尾
            stdout.join(1000); stderr.join(1000)

            val exit = if (timedOut) -2 else try { process.exitValue() } catch (_: Exception) { -1 }
            val text = synchronized(out) { out.toString() }.trim()
            Result(if (text.isEmpty()) "（执行完成，无输出）" else text, exit, timedOut)
        } catch (e: Exception) {
            Result("执行异常：${e.message}", -1)
        }
    }
}
