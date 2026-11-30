package com.yufanpin.tvlauncher.server

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.yufanpin.tvlauncher.data.AppRepository
import com.yufanpin.tvlauncher.data.ConfigStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

class LocalHttpServer(private val context: Context, private val port: Int = 8080) {
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()
    @Volatile private var running = false

    fun start() {
        if (running) return
        try {
            serverSocket = ServerSocket()
            serverSocket?.reuseAddress = true
            serverSocket?.bind(InetSocketAddress(port))
            running = true
            Thread {
                while (running) {
                    try {
                        val client = serverSocket?.accept() ?: break
                        pool.execute { handle(client) }
                    } catch (e: Exception) {
                        if (!running) break
                    }
                }
            }.apply { isDaemon = true }.start()
        } catch (e: Exception) {
            running = false
        }
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (_: Exception) {}
        pool.shutdownNow()
    }

    private fun handle(socket: Socket) {
        try {
            socket.soTimeout = 0
            val input = socket.getInputStream()
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), "UTF-8"))
            // 按字节逐个读头部行，直到空行；body 用同一个流按 Content-Length 字节数读，避免字节/字符混用导致阻塞
            val headerBytes = java.io.ByteArrayOutputStream()
            val one = ByteArray(1)
            var lineBuf = StringBuilder()
            var contentLength = 0
            val headers = mutableMapOf<String, String>()
            var requestLine = ""
            var readingHeaders = true
            while (readingHeaders) {
                val n = input.read(one, 0, 1)
                if (n <= 0) return
                val b = one[0].toInt()
                if (b == 10.toInt()) {
                    val line = lineBuf.toString().trimEnd('\r')
                    lineBuf.setLength(0)
                    if (requestLine.isEmpty()) {
                        requestLine = line
                    } else if (line.isEmpty()) {
                        readingHeaders = false
                    } else {
                        val h = line.split(":", limit = 2)
                        if (h.size == 2) headers[h[0].lowercase()] = h[1].trim()
                    }
                } else {
                    lineBuf.append(b.toChar())
                }
            }
            val parts = requestLine.split(" ")
            if (parts.size < 2) { socket.close(); return }
            val method = parts[0]
            val rawPath = parts[1]
            val query = mutableMapOf<String, String>()
            val path: String
            if (rawPath.contains("?")) {
                path = rawPath.substringBefore("?")
                rawPath.substringAfter("?").split("&").forEach {
                    val kv = it.split("=", limit = 2)
                    if (kv.size == 2) query[kv[0]] = URLDecoder.decode(kv[1], "UTF-8")
                }
            } else path = rawPath

            var token = query["token"] ?: ""
            headers.forEach { (k, v) -> if (k == "x-token") token = v }
            contentLength = headers["content-length"]?.toIntOrNull() ?: 0
            var body = ""
            if (contentLength > 0) {
                val bytes = ByteArray(contentLength)
                var total = 0
                while (total < contentLength) {
                    val n = input.read(bytes, total, contentLength - total)
                    if (n <= 0) break
                    total += n
                }
                body = String(bytes, 0, total, Charsets.UTF_8)
            }

            when {
                path == "/" || path == "/admin" -> respondHtml(writer)
                path == "/api/ping" -> respondJson(writer, "{\"ok\":true}")
                path == "/api/pair" && method == "POST" -> handlePair(writer, body)
                // 其余 API 一律要求已配对且 token 匹配；未配对(adminToken 为空)时全部拒绝
                path.startsWith("/api/") && !isAuthed(token) -> respondJson(writer, "{\"error\":\"未授权\"}", 401)
                path == "/api/logs" && method == "GET" -> handleLogs(writer, socket, query)
                path == "/api/apps" -> handleApps(writer)
                path == "/api/config" -> handleConfig(writer)
                path == "/api/weather" -> handleWeather(writer)
                path == "/api/hidden" && method == "POST" -> handleHidden(writer, body)
                path == "/api/order" && method == "POST" -> handleOrder(writer, body)
                path == "/api/city" && method == "POST" -> handleCity(writer, body)
                path == "/api/city/search" -> handleCitySearch(writer, query)
                path == "/api/permissions" -> handlePermissions(writer)
                path == "/api/command" && method == "POST" -> handleCommand(writer, body)
                else -> respondJson(writer, "{\"error\":\"not found\"}", 404)
            }
        } catch (e: Exception) {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun isAuthed(token: String): Boolean {
        val t = ConfigStore.adminToken
        return t.isNotEmpty() && t == token
    }

    private fun handlePair(writer: BufferedWriter, body: String) {
        try {
            val code = JSONObject(body).optString("code", "")
            if (code.isNotEmpty() && code == ConfigStore.pairCode) {
                val token = java.util.UUID.randomUUID().toString()
                ConfigStore.adminToken = token
                respondJson(writer, "{\"token\":\"$token\"}")
            } else {
                respondJson(writer, "{\"error\":\"配对码错误\"}", 403)
            }
        } catch (e: Exception) {
            respondJson(writer, "{\"error\":\"请求错误\"}", 400)
        }
    }

    private fun handleApps(writer: BufferedWriter) {
        val hidden = ConfigStore.hiddenApps
        val arr = JSONArray()
        AppRepository.listAllApps(context).forEach { app ->
            val o = JSONObject()
            o.put("pkg", app.packageName)
            o.put("label", app.label)
            o.put("system", app.isSystem)
            o.put("launchable", AppRepository.isLaunchable(context, app.packageName))
            o.put("hidden", hidden.contains(app.packageName))
            arr.put(o)
        }
        respondJson(writer, arr.toString())
    }

    private fun handleConfig(writer: BufferedWriter) {
        val o = JSONObject()
        o.put("city", ConfigStore.weatherCity)
        o.put("lat", ConfigStore.weatherLat)
        o.put("lon", ConfigStore.weatherLon)
        respondJson(writer, o.toString())
    }

    private fun handleHidden(writer: BufferedWriter, body: String) {
        try {
            val j = JSONObject(body)
            val pkg = j.optString("pkg", "")
            val hide = j.optBoolean("hide", false)
            if (pkg.isNotEmpty()) {
                if (hide) ConfigStore.addHidden(pkg) else ConfigStore.removeHidden(pkg)
                broadcastRefresh()
            }
            respondJson(writer, "{\"ok\":true}")
        } catch (e: Exception) { respondJson(writer, "{\"error\":\"bad\"}", 400) }
    }

    private fun handleOrder(writer: BufferedWriter, body: String) {
        try {
            val j = JSONObject(body)
            val pkg = j.optString("pkg", "")
            val dir = j.optInt("dir", 0)
            if (pkg.isNotEmpty()) {
                // 以当前可见列表为基础重建顺序
                val current = AppRepository.listApps(context).map { it.packageName }.toMutableList()
                if (current.isEmpty()) current.addAll(ConfigStore.appOrder)
                val idx = current.indexOf(pkg)
                if (idx >= 0) {
                    val target = idx + dir
                    if (target in 0 until current.size) {
                        java.util.Collections.swap(current, idx, target)
                        ConfigStore.appOrder = current
                        broadcastRefresh()
                    }
                }
            }
            respondJson(writer, "{\"ok\":true}")
        } catch (e: Exception) { respondJson(writer, "{\"error\":\"bad\"}", 400) }
    }

    private fun handleCity(writer: BufferedWriter, body: String) {
        try {
            val j = JSONObject(body)
            val city = j.optString("city", "")
            if (city.isNotEmpty()) {
                ConfigStore.weatherCity = city
                if (j.has("lat") && j.has("lon")) {
                    ConfigStore.weatherLat = j.optDouble("lat", ConfigStore.weatherLat)
                    ConfigStore.weatherLon = j.optDouble("lon", ConfigStore.weatherLon)
                }
            }
            respondJson(writer, "{\"ok\":true}")
        } catch (e: Exception) { respondJson(writer, "{\"error\":\"bad\"}", 400) }
    }

    private fun handleWeather(writer: BufferedWriter) {
        kotlinx.coroutines.runBlocking {
            val w = com.yufanpin.tvlauncher.weather.WeatherRepository.fetch()
            val o = JSONObject()
            o.put("temperature", w.temperature)
            o.put("description", w.description)
            o.put("city", w.city)
            respondJson(writer, o.toString())
        }
    }

    private fun handleCitySearch(writer: BufferedWriter, query: Map<String, String>) {
        val q = query["q"] ?: ""
        val result = com.yufanpin.tvlauncher.weather.CitySearch.search(q)
        respondJson(writer, result.toString())
    }

    private fun handlePermissions(writer: BufferedWriter) {
        val o = JSONObject()
        o.put("root", RootHelper.isRootAvailable())
        o.put("systemApp", RootHelper.isSystemApp(context))
        o.put("defaultHome", RootHelper.isDefaultHome(context))
        o.put("package", context.packageName)
        respondJson(writer, o.toString())
    }

    private fun handleCommand(writer: BufferedWriter, body: String) {
        var result = "已执行"
        try {
            val j = JSONObject(body)
            when (j.optString("cmd", "")) {
                "open_settings" -> {
                    val i = Intent(android.provider.Settings.ACTION_SETTINGS)
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(i)
                    result = "正在打开系统设置"
                }
                "home" -> {
                    val i = Intent(Intent.ACTION_MAIN)
                    i.addCategory(Intent.CATEGORY_HOME)
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(i)
                    result = "已返回桌面"
                }
                "refresh" -> { broadcastRefresh(); result = "已刷新桌面" }
                "uninstall" -> {
                    val pkg = j.optString("pkg", "")
                    if (pkg.isNotEmpty()) {
                        result = if (RootHelper.isRootAvailable()) {
                            val out = RootHelper.runRoot("pm uninstall -k --user 0 $pkg")
                            if (out.contains("Success", true)) {
                                broadcastRefresh()
                                "已静默卸载 $pkg"
                            } else "卸载失败：$out"
                        } else {
                            val i = Intent(Intent.ACTION_UNINSTALL_PACKAGE)
                            i.data = Uri.parse("package:$pkg")
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(i)
                            "已发起卸载，请在电视上确认"
                        }
                    } else result = "缺少包名"
                }
                "set_default_home" -> {
                    result = if (RootHelper.isRootAvailable()) {
                        val out = RootHelper.runRoot("cmd package set-home-activity ${context.packageName}/${context.packageName}.MainActivity")
                        "已下发默认桌面设置：$out"
                    } else "设备未 root，请在系统上手动选择默认桌面"
                }
                "grant_all" -> {
                    result = if (RootHelper.isRootAvailable()) {
                        RootHelper.grantAll(context)
                    } else "设备未 root，无法静默授权"
                }
            }
        } catch (e: Exception) { result = "执行失败：${e.message}" }
        respondJson(writer, JSONObject().put("result", result).toString())
    }

    private fun handleLogs(writer: BufferedWriter, socket: Socket, query: Map<String, String>) {
        val type = query["type"] ?: "system"
        try {
            writer.write("HTTP/1.1 200 OK\r\n")
            writer.write("Content-Type: text/event-stream; charset=UTF-8\r\n")
            writer.write("Cache-Control: no-cache\r\n")
            writer.write("Connection: keep-alive\r\n\r\n")
            writer.flush()
            val send: (String) -> Unit = { line ->
                try {
                    writer.write("data: ${line.replace("\n", " ")}\n\n")
                    writer.flush()
                } catch (_: Exception) {}
            }
            val end: () -> Unit = { send("[日志流已结束]") }
            send("[日志流已连接：${if (type == "kernel") "内核日志 dmesg" else "系统日志 logcat"}]")
            if (RootHelper.isRootAvailable()) {
                send("[权限] 已通过 root 提权，可读取全部应用与系统进程日志")
            } else {
                send("[提示] 设备未 root，仅能读取本应用可见内容；内核日志需 root")
            }
            if (type == "kernel") LogReader.startKernel(send, end) else LogReader.startSystem(send, end)
            // 保持连接直到客户端断开
            while (!socket.isClosed) {
                try { Thread.sleep(1000) } catch (_: Exception) { break }
                try {
                    if (socket.inputStream.available() > 0 && socket.inputStream.read() == -1) break
                } catch (_: Exception) { break }
            }
        } catch (e: Exception) {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun respondHtml(writer: BufferedWriter) {
        val html = WebPage.HTML
        writer.write("HTTP/1.1 200 OK\r\n")
        writer.write("Content-Type: text/html; charset=UTF-8\r\n")
        writer.write("Content-Length: ${html.toByteArray(Charsets.UTF_8).size}\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.write(html)
        writer.flush()
    }

    private fun respondJson(writer: BufferedWriter, json: String, code: Int = 200) {
        val reason = if (code == 200) "OK" else if (code == 401) "Unauthorized" else "Error"
        writer.write("HTTP/1.1 $code $reason\r\n")
        writer.write("Content-Type: application/json; charset=UTF-8\r\n")
        writer.write("Content-Length: ${json.toByteArray(Charsets.UTF_8).size}\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.write(json)
        writer.flush()
    }

    fun broadcastRefresh() {
        RefreshBus.emit()
    }
}
