package com.yufanpin.tvlauncher.server

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue

/**
 * APK 安装队列（单个与多个共用同一入口）。
 *
 * Android 的 `pm install` 不能并发执行（并发会锁冲突导致安装失败），
 * 因此这里用单Worker串行消费队列；前端仍可一次性提交多个 APK，
 * 每个任务独立状态，通过 /api/install/status 轮询进度。
 *
 * 状态流转：queued → installing → success / failed
 */
object InstallQueue {

    private data class Task(
        val id: String,
        val name: String,
        val apk: File,
        @Volatile var status: String = "queued",
        @Volatile var result: String = "",
        /** 结束时间戳（毫秒）；0 表示尚未结束 */
        @Volatile var finishedAt: Long = 0L
    )

    private val tasks = ConcurrentHashMap<String, Task>()
    private val queue = LinkedBlockingQueue<Task>()
    @Volatile private var workerStarted = false

    /** 提交一个 APK 安装任务，立即返回任务 ID */
    fun enqueue(context: Context, name: String, bytes: ByteArray): String {
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "upload.apk" }
        val id = "${System.currentTimeMillis()}_${(Math.random() * 100000).toInt()}"
        val dir = File(context.cacheDir, "incoming")
        if (!dir.exists()) dir.mkdirs()
        val apk = File(dir, "${id}_$safeName")
        // 写入与入队之间存在窗口期，登记为处理中，避免并发的清理把它删掉
        markInFlight(apk.absolutePath)
        try {
            apk.writeBytes(bytes)
        } catch (e: Exception) {
            unmarkInFlight(apk.absolutePath)
            try { apk.delete() } catch (_: Exception) {}
            throw e
        }
        val task = Task(id, safeName, apk)
        tasks[id] = task
        queue.offer(task)
        startWorker()
        return id
    }

    private fun startWorker() {
        if (workerStarted) return
        synchronized(this) {
            if (workerStarted) return
            workerStarted = true
        }
        Thread {
            while (true) {
                val task = queue.take()
                runTask(task)
            }
        }.apply { isDaemon = true }.start()
    }

    private fun runTask(task: Task) {
        task.status = "installing"
        try {
            if (!RootHelper.isRootAvailable()) {
                task.status = "failed"
                task.result = "设备未 root，无法静默安装"
                return
            }
            // 安装前先移除旧版本，避免 -r 在某些 ROM 上失败；超时保护防止 pm 卡死
            val out = RootHelper.runRoot("pm install -r -g ${task.apk.absolutePath}")
            val ok = out.contains("Success", true)
            task.status = if (ok) "success" else "failed"
            task.result = if (ok) "安装成功" else "安装失败：$out"
        } catch (e: Exception) {
            task.status = "failed"
            task.result = "安装异常：${e.message}"
        } finally {
            // 记录结束时间，供 purgeStaleTasks 清理陈旧记录
            task.finishedAt = System.currentTimeMillis()
            // 安装完成后删除临时 APK，避免缓存堆积
            try {
                unmarkInFlight(task.apk.absolutePath)
                task.apk.delete()
            } catch (_: Exception) {}
        }
    }

    /** 返回全部任务状态（JSON 数组），前端轮询用 */
    fun snapshot(): JSONArray {
        // 顺带清理陈旧的历史任务：否则 tasks 无限增长，
        // 内存持续上涨且 /api/install/status 响应越来越大。
        // 注意不能立即删除刚完成的任务——前端还在轮询读取它的最终状态，
        // 因此保留最近 5 分钟内完成的任务
        purgeStaleTasks()
        val arr = JSONArray()
        tasks.values.sortedBy { it.id }.forEach { t ->
            arr.put(JSONObject()
                .put("id", t.id)
                .put("name", t.name)
                .put("status", t.status)
                .put("result", t.result))
        }
        return arr
    }

    /** 删除 5 分钟前就已结束的任务记录 */
    private fun purgeStaleTasks() {
        val cutoff = System.currentTimeMillis() - 5 * 60 * 1000L
        tasks.entries.removeIf { e ->
            val t = e.value
            (t.status == "success" || t.status == "failed") && t.finishedAt in 1..cutoff
        }
    }

    /** 清理已完成的任务记录（保留队列中的），避免无限增长 */
    fun clearFinished() {
        tasks.entries.removeIf { it.value.status == "success" || it.value.status == "failed" }
    }

    /** 正在处理中（写入/安装）的文件绝对路径，清理时必须跳过 */
    private val inFlight = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** 登记一个正在处理的文件，防止清理时被误删 */
    fun markInFlight(path: String) { inFlight.add(path) }

    /** 取消登记 */
    fun unmarkInFlight(path: String) { inFlight.remove(path) }

    /**
     * 清理 incoming 目录里的残留 APK。
     * 安装完成后本应立即删除，但若进程被杀、安装中断或旧版本遗留，文件会残留占用存储。
     * @param maxAgeMs 只删除早于该时长的文件；传 0 表示立即删除所有非处理中的文件
     * @return 删除的文件数与释放的字节数
     */
    fun cleanupStaleApks(context: Context, maxAgeMs: Long = 60_000L): Pair<Int, Long> {
        var count = 0
        var bytes = 0L
        try {
            val dir = File(context.cacheDir, "incoming")
            if (!dir.exists()) return 0 to 0L
            val now = System.currentTimeMillis()
            // 正在队列中等待安装的文件不能删
            val pending = tasks.values.map { it.apk.absolutePath }.toSet()
            dir.listFiles()?.forEach { f ->
                if (!f.isFile) return@forEach
                // 正在写入或正在安装的文件不能删
                if (pending.contains(f.absolutePath)) return@forEach
                if (inFlight.contains(f.absolutePath)) return@forEach
                // 超过阈值才删（maxAgeMs=0 时立即删）
                if (maxAgeMs > 0 && now - f.lastModified() < maxAgeMs) return@forEach
                val size = f.length()
                if (f.delete()) { count++; bytes += size }
            }
        } catch (_: Exception) {}
        return count to bytes
    }
}
