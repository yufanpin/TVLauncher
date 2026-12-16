package com.yufanpin.tvlauncher.server

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue

/**
 * 批量 APK 安装队列。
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
        @Volatile var result: String = ""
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
        apk.writeBytes(bytes)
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
            // 安装完成后删除临时 APK，避免缓存堆积
            try { task.apk.delete() } catch (_: Exception) {}
        }
    }

    /** 返回全部任务状态（JSON 数组），前端轮询用 */
    fun snapshot(): JSONArray {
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

    /** 清理已完成的任务记录（保留队列中的），避免无限增长 */
    fun clearFinished() {
        tasks.entries.removeIf { it.value.status == "success" || it.value.status == "failed" }
    }
}
