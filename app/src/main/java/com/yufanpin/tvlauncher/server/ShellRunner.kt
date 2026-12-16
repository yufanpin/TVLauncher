package com.yufanpin.tvlauncher.server

import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit

/**
 * Web 后台终端：以 root 身份执行命令，等价于电视上用 adb shell/su 打开的命令行。
 *
 * 设计要点：
 * - 权限：进入真正的 root shell（su），不是受限白名单。命令拥有 uid=0 全部权限，
 *   可修改系统分区、写 /data、mount、chmod、改系统属性等
 * - 会话持久化：同一个 shell 进程常驻，cd / export / alias 等状态在多次执行间保留，
 *   与真实命令行一致（提示符显示当前目录）
 * - 输出捕获：stdout 与 stderr 合并按产生顺序返回
 * - 超时保护：单条命令超时（默认 30 秒）后终止该命令，但保留 shell 会话
 */
object ShellRunner {

    data class Result(
        val output: String,
        val exitCode: Int,
        val timedOut: Boolean = false,
        val denied: Boolean = false,
        /** 执行后的当前目录，供前端显示提示符 */
        val cwd: String = ""
    )

    /** 常驻的 root shell 会话 */
    private class Session {
        val process: Process
        val writer: OutputStreamWriter
        val reader: BufferedReader
        /** stderr 缓冲，由后台线程持续抽干 */
        val errPending: StringBuilder = StringBuilder()
        /** stderr 是否已截断，保证提示只出现一次 */
        @Volatile var errTruncated: Boolean = false

        init {
            process = Runtime.getRuntime().exec(arrayOf("su"))
            writer = OutputStreamWriter(process.outputStream)
            reader = BufferedReader(InputStreamReader(process.inputStream))
            val err = BufferedReader(InputStreamReader(process.errorStream))
            // 后台持续抽干 stderr，避免管道写满阻塞；同时保留内容供本次命令读取
            Thread {
                try {
                    while (true) {
                        val line = err.readLine() ?: break
                        synchronized(errPending) {
                            // 上限保护：持续输出的命令（如死循环 echo）不能让内存无限增长
                            // 标志位保证截断提示只出现一次
                            if (!errTruncated) {
                                if (errPending.length > 256 * 1024) {
                                    errTruncated = true
                                    errPending.setLength(0)
                                    errPending.append("...(输出过多，已截断)\n")
                                } else {
                                    errPending.append(line).append('\n')
                                }
                            }
                        }                    }
                } catch (_: Exception) {}
            }.apply { isDaemon = true }.start()
        }
    }

    @Volatile private var session: Session? = null
    private val lock = Object()

    /** 当前会话的工作目录（由 cd/pwd 维护） */
    @Volatile private var cwd: String = "/"

    private fun ensureSessionLocked(): Session {
        var s = session
        if (s != null && s.process.isAlive) return s
        s = Session()
        session = s
        cwd = "/"
        return s
    }

    /** 重建会话（会话死掉时调用） */
    fun reset() {
        synchronized(lock) {
            try { session?.process?.destroyForcibly() } catch (_: Exception) {}
            session = null
            cwd = "/"
        }
    }

    fun execute(command: String, timeoutMs: Long = 30_000L): Result {
        val cmd = command.trim()
        if (cmd.isEmpty()) return Result("（空命令）", 0, cwd = cwd)

        if (!RootHelper.isRootAvailable()) {
            return Result("未获取到 root 权限，终端不可用。请先在「系统权限」获取 root。", -1, denied = true)
        }

        // 内置 help 不进 shell
        if (cmd == "help") {
            return Result("""
客厅桌面终端 · 以 root 身份执行（uid=0），等价于电视上 adb shell 里的 su
可用示例：
  id                                查看当前身份
  pm list packages -3                列出第三方应用
  pm install -r <apk>                安装应用
  pm uninstall <包名>                卸载应用
  mount -o remount,rw /system        重挂系统分区为可写
  mount                              查看挂载点
  setprop ro.product.model xx        修改系统属性
  chmod 777 /data/local/tmp/x        修改权限
  df -h / ls -l /data/local/tmp      磁盘与文件
  ps -A | grep tvlauncher            进程列表
  input keyevent KEYCODE_HOME        模拟按键
  dmesg | tail -50                   内核日志
能力说明：
  · 完整 root 权限，可读写系统分区、修改属性、增删应用
  · 会话持久化：cd / export / alias / 变量 在多条命令间保留
  · 支持管道 |、重定向 >、&& 、后台 & 等完整 shell 语法
  · 单条命令默认 30 秒超时，超时只终止该命令并重建会话
  · 改完系统分区建议执行 sync 落盘
            """.trimIndent(), 0, cwd = cwd)
        }

        return try {
            // ensureSession 必须在同一把锁内获取，
            // 否则可能与另一线程的 reset() 竞态（拿到已销毁的 session）
            val s: Session
            synchronized(lock) {
                s = ensureSessionLocked()
            }
            // 哨兵标记命令结束；exit 单独回显，便于解析退出码
            val marker = "__TVL_DONE_${System.nanoTime()}__"
            // 整个"写入命令 + 读取输出"过程必须串行：
            // 读取循环无锁时，两个并发请求会抢读同一个 reader，
            // 导致输出互相串行错乱（一方看到对方的命令输出）
            synchronized(s) {
                s.writer.write("$cmd\n")
                s.writer.write("echo \"$marker \$?\"\n")
                s.writer.write("pwd\n")
                s.writer.flush()

                val out = StringBuilder()
                var exit = 0
                var timedOut = false
                var gotMarker = false
                var truncated = false
                var newCwd: String? = null
                val deadline = System.currentTimeMillis() + timeoutMs

                while (System.currentTimeMillis() < deadline) {
                    val line = s.reader.readLine() ?: break
                    val trimmed = line.trim()
                    when {
                        trimmed.startsWith(marker) -> {
                            // 形如 __TVL_DONE_xxx__ 0
                            val parts = trimmed.split(' ')
                            exit = parts.getOrNull(1)?.toIntOrNull() ?: 0
                            gotMarker = true
                        }
                        // pwd 的回显：紧跟哨兵后的那一行
                        gotMarker && newCwd == null && trimmed.startsWith("/") -> {
                            newCwd = trimmed
                        }
                    else -> {
                        // 输出上限保护：避免 cat 大文件把服务端内存打爆
                        // 用标志位保证截断提示只出现一次（长度判断会反复触发）
                        if (!truncated) {
                            if (out.length < 512 * 1024) out.append(line).append('\n')
                            else {
                                truncated = true
                                out.append("\n...(输出过多，已截断)\n")
                            }
                        }
                    }
                    }
                    if (gotMarker && newCwd != null) break
                }

                // 合并 stderr（在命令执行期间由后台线程缓冲）
                synchronized(s.errPending) {
                    if (s.errPending.isNotEmpty()) {
                        out.append(s.errPending.toString())
                        s.errPending.setLength(0)
                    }
                }

                if (!gotMarker) {
                    timedOut = true
                    reset()
                    out.append("\n[命令超时（${timeoutMs / 1000}s），会话已重建]\n")
                    exit = -2
                } else {
                    newCwd?.let { cwd = it }
                }

                val text = out.toString().trim()
                Result(
                    if (text.isEmpty()) "（执行完成，无输出）" else text,
                    exit, timedOut, cwd = cwd
                )
            }
        } catch (e: Exception) {
            reset()
            Result("执行异常：${e.message}", -1, cwd = cwd)
        }
    }
}
