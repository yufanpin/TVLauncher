package com.yufanpin.tvlauncher.server

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import com.yufanpin.tvlauncher.data.AppInfo
import com.yufanpin.tvlauncher.data.AppRepository
import com.yufanpin.tvlauncher.data.ConfigStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.concurrent.Executors

class LocalHttpServer(private val context: Context, private val port: Int = 8080) {
    private var serverSocket: ServerSocket? = null
    // 有界线程池：无上限时，慢请求（如天气外网访问）会把线程数撑爆
    private val pool = Executors.newFixedThreadPool(16) { r ->
        Thread(r, "tvl-http").apply { isDaemon = true }
    }
    /**
     * SSE（日志流）专用线程池。
     * 日志流是长连接，会一直占用线程直到客户端断开。
     * 若与普通请求共用线程池，几个 SSE 连接就能把工作线程占满，
     * 导致所有接口（含天气、应用列表）全部无响应。
     */
    private val ssePool = Executors.newCachedThreadPool { r ->
        Thread(r, "tvl-sse").apply { isDaemon = true }
    }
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
        ssePool.shutdownNow()
        // 停止共享日志流，回收 logcat/dmesg 进程
        LogHub.shutdown()
    }

    private fun handle(socket: Socket) {
        // out 用于 finally 关闭；writer 是 try 内的非空局部变量
        var out: BufferedWriter? = null
        // SSE 场景 socket 已移交 ssePool，此处不能再关闭
        var handedOff = false
        try {
            // 读超时：防止客户端连上却不发数据（慢连接）时线程被永久占住。
            // 线程池无上限，超时缺失等于开放 DoS
            socket.soTimeout = 30_000
            val input = socket.getInputStream()
            val writer = BufferedWriter(OutputStreamWriter(socket.getOutputStream(), "UTF-8"))
            out = writer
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
            var bodyBytes = ByteArray(0)
            if (contentLength > 0) {
                // 大文件上传（APK 可达 70MB+）需要放宽读超时，
                // 否则经 adb forward/WiFi 慢速传输时 30 秒读超时会直接断连
                try { socket.soTimeout = 300_000 } catch (_: Exception) {}
                val bytes = ByteArray(contentLength)
                var total = 0
                while (total < contentLength) {
                    val n = input.read(bytes, total, contentLength - total)
                    if (n <= 0) break
                    total += n
                }
                bodyBytes = if (total == contentLength) {
                    // 读满时直接用原数组，不再 copyOf（70MB 文件复制会瞬时翻倍内存）
                    bytes
                } else {
                    bytes.copyOf(total)
                }
                // 只有小的文本请求体才转字符串；二进制大文件转 UTF-8 字符串
                // 会额外占用同量级内存，在内存紧张的盒子上直接 OOM
                if (contentLength <= 1024 * 1024) body = String(bodyBytes, Charsets.UTF_8)
                // 读完 body 恢复默认超时，避免后续处理被无限拖住
                try { socket.soTimeout = 30_000 } catch (_: Exception) {}
            }
            if (path.startsWith("/api/install") && method == "POST") {
                android.util.Log.i("TVL", "install upload: expect=$contentLength got=${bodyBytes.size}")
            }

            // 所有 POST（写操作）都让应用列表/运行应用缓存失效，
            // 避免装完应用后后台列表 30 秒内不更新。静态广播在 Android 8+ 不可靠，
            // 走这里最稳妥且无副作用
            if (method == "POST") invalidateAppCache()

            when {
                path == "/" || path == "/admin" -> respondHtml(writer)
                path == "/api/ping" -> respondJson(writer, "{\"ok\":true}")
                path == "/api/pair" && method == "POST" -> handlePair(writer, body)
                // 其余 API 一律要求已配对且 token 匹配；未配对(adminToken 为空)时全部拒绝
                path.startsWith("/api/") && !isAuthed(token) -> respondJson(writer, "{\"error\":\"未授权\"}", 401)
                // SSE 日志流是长连接，会一直占用线程，必须交给专用线程池，
                // 否则几个日志连接就能占满工作线程，导致所有接口无响应
                path == "/api/logs" && method == "GET" -> {
                    handedOff = true
                    ssePool.execute { handleLogs(writer, socket, query) }
                    return
                }
                path == "/api/apps" -> handleApps(writer, query)
                path == "/api/config" -> handleConfig(writer)
                path == "/api/admininfo" && method == "POST" -> handleAdminInfo(writer, body)
                path == "/api/favorites" && method == "POST" -> handleFavorites(writer, body)
                path == "/api/unhideall" && method == "POST" -> handleUnhideAll(writer)
                path == "/api/allapps" && method == "POST" -> handleAllApps(writer, body)
                path == "/api/weather" -> handleWeather(writer)
                path == "/api/hidden" && method == "POST" -> handleHidden(writer, body)
                path == "/api/disable" && method == "POST" -> handleDisable(writer, body)
                path == "/api/order" && method == "POST" -> handleOrder(writer, body)
                path == "/api/city" && method == "POST" -> handleCity(writer, body)
                path == "/api/city/search" -> handleCitySearch(writer, query)
                path == "/api/permissions" -> handlePermissions(writer)
                path == "/api/storage" -> handleStorage(writer)
                path == "/api/usage" -> handleUsage(writer, query)
                path == "/api/running" -> handleRunning(writer, query)
                path == "/api/running/config" && method == "POST" -> handleRunningConfig(writer, body)
                path == "/api/running/kill" && method == "POST" -> handleRunningKill(writer, body)
                path == "/api/files" -> handleFiles(writer, query)
                path == "/api/delete" && method == "POST" -> handleDelete(writer, body)
                path == "/api/upload" && method == "POST" -> handleUpload(writer, bodyBytes, query)
                path == "/api/command" && method == "POST" -> handleCommand(writer, body)
                path == "/api/open" && method == "POST" -> handleOpen(writer, body)
                path == "/api/shell" && method == "POST" -> handleShell(writer, body)
                path == "/api/shell/reset" && method == "POST" -> {
                    ShellRunner.reset()
                    respondJson(writer, "{\"ok\":true}")
                }
                path == "/api/install" && method == "POST" -> handleBatchInstall(writer, bodyBytes, query)
                path == "/api/install/status" -> handleInstallStatus(writer, query)
                path == "/api/install/cleanup" && method == "POST" -> {
                    // 手动清理：强制删除所有非排队中的临时包（队列中的正在安装，不能删）
                    val (count, bytes) = InstallQueue.cleanupStaleApks(context, 0L)
                    respondJson(writer, JSONObject()
                        .put("ok", true)
                        .put("count", count)
                        .put("bytes", bytes)
                        .put("result", if (count > 0)
                            "已清理 $count 个临时安装包，释放 ${bytes / 1024 / 1024}MB"
                        else "没有需要清理的临时安装包")
                        .toString())
                }
                else -> respondJson(writer, "{\"error\":\"not found\"}", 404)
            }
        } catch (e: Exception) {
            // 异常时尽量回一个错误，避免客户端一直等待
            try {
                out?.write("HTTP/1.1 500 Internal Server Error\r\nContent-Type: application/json; charset=UTF-8\r\nConnection: close\r\n\r\n{\"error\":\"服务器内部错误\"}")
                out?.flush()
            } catch (_: Exception) {}
        } finally {
            // 必须关闭：否则每个成功请求都泄漏一个 socket 与 writer，长期运行耗尽文件描述符
            // 已移交 SSE 线程池的连接由那边负责收尾
            if (!handedOff) {
                try { out?.close() } catch (_: Exception) {}
                try { socket.close() } catch (_: Exception) {}
            }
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

    // ── 重型接口缓存（应用列表/运行应用每次要跑几十次 IPC 或 root 命令，0.5~1.6s）──
    // 包安装/卸载时会由 PackageChangeReceiver 调 invalidateAppCache() 主动失效
    @Volatile private var appsCache: String? = null
    @Volatile private var appsCacheAt = 0L
    @Volatile private var runningCache: String? = null
    @Volatile private var runningCacheAt = 0L

    /** 包变化时主动清缓存，避免安装应用后后台列表 30 秒不更新 */
    fun invalidateAppCache() {
        appsCache = null
        appsCacheAt = 0L
        runningCache = null
        runningCacheAt = 0L
    }

    private fun handleApps(writer: BufferedWriter, query: Map<String, String>) {
        val cached = appsCache
        // force=1：前端手动刷新，跳过缓存重新枚举应用
        if (query["force"] != "1" && cached != null &&
            System.currentTimeMillis() - appsCacheAt < 15_000L) {
            respondJson(writer, cached)
            return
        }
        val result = buildAppsJson()
        appsCache = result
        appsCacheAt = System.currentTimeMillis()
        respondJson(writer, result)
    }

    private fun buildAppsJson(): String {
        val hidden = ConfigStore.hiddenApps
        val favs = ConfigStore.favorites
        val disabled = listDisabledPackages()
        // 分组：0=桌面收藏(按收藏顺序) 1=可启动未隐藏 2=可启动已隐藏 3=无启动入口
        fun group(app: AppInfo, launchable: Boolean): Int = when {
            launchable && !hidden.contains(app.packageName) && favs.contains(app.packageName) -> 0
            launchable && !hidden.contains(app.packageName) -> 1
            launchable -> 2
            else -> 3
        }
        val reallyInstalled = listReallyInstalledPackages()
        val decorated = AppRepository.listAllApps(context).map { app ->
            val launchable = AppRepository.isLaunchable(context, app.packageName)
            Triple(app, launchable, group(app, launchable))
        }.filter { (app, launchable, _) ->
            // 排除已卸载但保留数据（pm uninstall -k）的包：它们仍留在已安装列表里，
            // 但安装目录已被删除，不该继续出现在后台列表中
            launchable || reallyInstalled == null || reallyInstalled.contains(app.packageName)
        }
        val sorted = decorated.sortedWith(
            compareBy<Triple<AppInfo, Boolean, Int>> { it.third }
                .thenBy {
                    if (it.third == 0) {
                        val i = favs.indexOf(it.first.packageName)
                        if (i >= 0) i else Int.MAX_VALUE
                    } else Int.MAX_VALUE
                }
                .thenBy { it.first.label }
        )
        val arr = JSONArray()
        sorted.forEach { (app, launchable, _) ->
            val o = JSONObject()
            o.put("pkg", app.packageName)
            o.put("label", app.label)
            o.put("system", app.isSystem)
            o.put("launchable", launchable)
            o.put("hidden", hidden.contains(app.packageName))
            o.put("favorite", favs.contains(app.packageName))
            o.put("disabled", disabled.contains(app.packageName))
            arr.put(o)
        }
        return arr.toString()
    }

    /** 已被禁用（disable-user）的包名集合；未 root 返回空集 */
    /**
     * 应用的安装目录是否真实存在。
     * `pm uninstall -k` 会保留数据记录，导致已卸载的应用仍出现在
     * getInstalledPackages 结果里；只有检查真实安装目录才能区分。
     */
    private fun isPackageDirExists(pkg: String): Boolean {
        if (!RootHelper.isRootAvailable()) return true
        return try {
            val out = RootHelper.runRoot("pm path $pkg")
            // pm path 对已卸载但保留数据的包会输出 "package:" 空路径
            out.lineSequence().any { it.trim().startsWith("package:") && it.trim().length > 8 }
        } catch (_: Exception) {
            true
        }
    }

    /**
     * 一次 root 调用拿到所有"真实存在安装目录"的包名。
     * pm list packages -f 会输出 package:<apk路径>=<包名>，
     * 其中 pm uninstall -k 保留数据的包已无真实路径，不会出现在结果里。
     */
    private fun listReallyInstalledPackages(): Set<String>? {
        if (!RootHelper.isRootAvailable()) return null
        return try {
            RootHelper.runRoot("pm list packages -f")
                .lineSequence()
                .map { it.trim() }
                .filter { it.startsWith("package:") }
                .mapNotNull { line ->
                    // package:/data/app/xxx/base.apk=com.foo.bar  →  com.foo.bar
                    val eq = line.lastIndexOf('=')
                    if (eq > 0) line.substring(eq + 1).trim() else null
                }
                .filter { it.isNotEmpty() }
                .toSet()
        } catch (_: Exception) {
            null
        }
    }

    private fun listDisabledPackages(): Set<String> {
        if (!RootHelper.isRootAvailable()) return emptySet()
        return try {
            RootHelper.runRoot("pm list packages -d")
                .lineSequence()
                .filter { it.startsWith("package:") }
                .map { it.removePrefix("package:").trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    /** 强制禁用 / 恢复应用（pm disable-user 可逆，数据保留）；执行后用 pm list -d 复核真实状态 */
    private fun handleDisable(writer: BufferedWriter, body: String) {
        try {
            val j = JSONObject(body)
            val pkg = j.optString("pkg", "")
            val disable = j.optBoolean("disable", true)
            if (pkg.isEmpty()) {
                respondJson(writer, "{\"error\":\"缺少包名\"}", 400); return
            }
            if (pkg == context.packageName) {
                respondJson(writer, "{\"error\":\"不能禁用桌面自身\"}", 400); return
            }
            if (!RootHelper.isRootAvailable()) {
                respondJson(writer, "{\"error\":\"设备未 root，无法禁用/启用应用；可改用「隐藏」或「卸载」\"}", 400); return
            }
            val cmd = if (disable) "pm disable-user --user 0 $pkg" else "pm enable $pkg"
            RootHelper.runRoot(cmd)
            // 不信任命令回显，用禁用清单复核真实状态
            val nowDisabled = listDisabledPackages().contains(pkg)
            val ok = if (disable) nowDisabled else !nowDisabled
            if (ok) {
                broadcastRefresh()
                val msg = if (disable) "已禁用 $pkg（数据保留，可随时启用恢复）" else "已启用 $pkg"
                respondJson(writer, JSONObject().put("result", msg).toString())
            } else {
                respondJson(writer, "{\"error\":\"命令已执行但未生效：${pkg}\"}", 500)
            }
        } catch (e: Exception) {
            respondJson(writer, "{\"error\":\"执行失败：${e.message}\"}", 500)
        }
    }

    private fun handleConfig(writer: BufferedWriter) {
        val o = JSONObject()
        o.put("city", ConfigStore.weatherCity)
        o.put("lat", ConfigStore.weatherLat)
        o.put("lon", ConfigStore.weatherLon)
        o.put("showAdminInfo", ConfigStore.showAdminInfo)
        o.put("showSettingsButton", ConfigStore.showSettingsButton)
        o.put("favorites", JSONArray(ConfigStore.favorites))
        o.put("allAppsEnabled", ConfigStore.allAppsEnabled)
        o.put("selfPkg", context.packageName)
        respondJson(writer, o.toString())
    }

    private fun handleAdminInfo(writer: BufferedWriter, body: String) {
        try {
            val j = JSONObject(body)
            if (j.has("show")) ConfigStore.showAdminInfo = j.optBoolean("show", false)
            if (j.has("showSettings")) ConfigStore.showSettingsButton = j.optBoolean("showSettings", true)
            broadcastRefresh()
            respondJson(writer, "{\"ok\":true,\"showAdminInfo\":${ConfigStore.showAdminInfo},\"showSettingsButton\":${ConfigStore.showSettingsButton}}")
        } catch (e: Exception) {
            respondJson(writer, "{\"error\":\"bad\"}", 400)
        }
    }

    private fun handleFavorites(writer: BufferedWriter, body: String) {
        try {
            val arr = JSONObject(body).optJSONArray("pkgs") ?: JSONArray()
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val p = arr.optString(i, "")
                if (p.isNotEmpty() && !list.contains(p)) list.add(p)
            }
            ConfigStore.favorites = list
            broadcastRefresh()
            respondJson(writer, JSONObject().put("ok", true).put("favorites", JSONArray(ConfigStore.favorites)).toString())
        } catch (e: Exception) { respondJson(writer, "{\"error\":\"bad\"}", 400) }
    }

    private fun handleAllApps(writer: BufferedWriter, body: String) {
        try {
            val enabled = JSONObject(body).optBoolean("enabled", false)
            ConfigStore.allAppsEnabled = enabled
            broadcastRefresh()
            respondJson(writer, "{\"ok\":true,\"allAppsEnabled\":$enabled}")
        } catch (e: Exception) { respondJson(writer, "{\"error\":\"bad\"}", 400) }
    }

    private fun handleUnhideAll(writer: BufferedWriter) {
        ConfigStore.hiddenApps = emptySet()
        broadcastRefresh()
        respondJson(writer, "{\"ok\":true}")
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
                val changed = ConfigStore.weatherCity != city
                ConfigStore.weatherCity = city
                if (j.has("lat") && j.has("lon")) {
                    ConfigStore.weatherLat = j.optDouble("lat", ConfigStore.weatherLat)
                    ConfigStore.weatherLon = j.optDouble("lon", ConfigStore.weatherLon)
                }
                // 切换城市后立即让桌面重新拉取天气，否则桌面会一直显示旧城市的数据
                if (changed) RefreshBus.emitWeather()
            }
            respondJson(writer, "{\"ok\":true}")
        } catch (e: Exception) { respondJson(writer, "{\"error\":\"bad\"}", 400) }
    }

    private fun handleWeather(writer: BufferedWriter) {
        kotlinx.coroutines.runBlocking {
            // 优先读本地缓存：后台要看的是"桌面上正在显示的那份数据"及其新鲜度，
            // 而不是每次访问都发一次请求把缓存刷成 0 小时
            val repo = com.yufanpin.tvlauncher.weather.WeatherRepository
            val cached = repo.loadCached()
            val fresh = cached != null && cached.cachedAt > 0 &&
                (System.currentTimeMillis() - cached.cachedAt) < 10 * 60 * 1000L
            // 缓存够新直接用；否则尝试请求新数据，请求失败则回退到缓存（后台始终有内容可看）
            val fetched = if (fresh) null else repo.fetchBundle()
            // 请求成功后写回缓存：保证后台与桌面读到同一份数据，不会出现两端温度不一致
            if (fetched != null && fetched.success) repo.saveCached(fetched)
            val bundle = when {
                fetched != null && fetched.success -> fetched
                cached != null -> cached
                fetched != null -> fetched
                else -> com.yufanpin.tvlauncher.weather.WeatherBundle(
                    com.yufanpin.tvlauncher.weather.Weather("--°C", "天气暂不可用", com.yufanpin.tvlauncher.data.ConfigStore.weatherCity),
                    emptyList(), success = false
                )
            }
            val o = JSONObject()
            o.put("temperature", bundle.current.temperature)
            o.put("description", bundle.current.description)
            o.put("city", bundle.current.city)
            val arr = JSONArray()
            bundle.daily.forEach { d ->
                val j = JSONObject()
                j.put("weekday", d.weekday)
                j.put("date", d.dateLabel)
                j.put("desc", d.description)
                j.put("max", d.max)
                j.put("min", d.min)
                arr.put(j)
            }
            o.put("daily", arr)
            // 缓存信息：后台据此提示数据新鲜度（桌面上不显示）
            // 写回缓存后重新读取，保证时间戳是本次数据的真实获取时间
            val latest = repo.loadCached()
            val cachedAt = latest?.cachedAt ?: cached?.cachedAt ?: 0L
            o.put("cachedAt", cachedAt)
            val ageMs = if (cachedAt > 0) System.currentTimeMillis() - cachedAt else -1L
            o.put("cacheAgeHours", if (ageMs >= 0) ageMs / 3_600_000L else -1L)
            o.put("cacheAgeMinutes", if (ageMs >= 0) ageMs / 60_000L else -1L)
            // 具体更新时间（设备本地时区，格式 12-03 15:30），后台直接显示
            o.put("updatedAt", if (cachedAt > 0)
                java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.US).format(java.util.Date(cachedAt))
            else "")
            // 是否显示的是缓存数据（本次未取到实时数据）
            val usingCache = !(fetched != null && fetched.success)
            o.put("fromCache", usingCache)
            respondJson(writer, o.toString())
        }
    }

    private fun handleCitySearch(writer: BufferedWriter, query: Map<String, String>) {
        val q = query["q"] ?: ""
        val result = com.yufanpin.tvlauncher.weather.CitySearch.search(q)
        respondJson(writer, result.toString())
    }

    // ── 应用使用时长 / 后台在线应用 ──

    /** 查询结果缓存：5 分钟内复用，避免用户反复切 tab 时反复查询系统 */
    @Volatile private var usageCache: com.yufanpin.tvlauncher.data.UsageStatsStore.Snapshot? = null
    @Volatile private var usageCacheAt = 0L

    private fun handleUsage(writer: BufferedWriter, query: Map<String, String>) {
        try {
            val days = (query["days"] ?: "7").toIntOrNull()?.coerceIn(1, 30) ?: 7
            val cached = usageCache
            val fresh = cached != null && cached.days == days &&
                System.currentTimeMillis() - usageCacheAt < 5 * 60 * 1000L
            val snap = if (fresh) cached!! else {
                val s = com.yufanpin.tvlauncher.data.UsageStatsStore.query(context, days)
                usageCache = s
                usageCacheAt = System.currentTimeMillis()
                s
            }
            val o = JSONObject()
            o.put("ok", true)
            o.put("granted", snap.granted)
            o.put("days", snap.days)
            o.put("totalTodayMs", snap.totalTodayMs)
            o.put("totalWeekMs", snap.totalWeekMs)
            o.put("updatedAt", snap.updatedAt)
            val daily = JSONArray()
            snap.totalDaily.forEach { p -> daily.put(JSONObject().put("date", p.date).put("ms", p.ms)) }
            o.put("totalDaily", daily)

            // 小时分布：系统 INTERVAL_HOURLY + 本地采样取较大，用于"什么时间段观看"
            val hoursObj = JSONObject()
            snap.hoursByDate.forEach { (date, arr) ->
                val arrH = JSONArray()
                arr.forEach { arrH.put(it) }
                hoursObj.put(date, arrH)
            }
            o.put("hoursByDate", hoursObj)

            val items = JSONArray()
            snap.items.forEach { a ->
                val j = JSONObject()
                j.put("pkg", a.pkg)
                j.put("label", a.label)
                j.put("todayMs", a.todayMs)
                j.put("weekMs", a.weekMs)
                j.put("lastUsedAt", a.lastUsedAt)
                val d = JSONArray()
                a.daily.forEach { p -> d.put(JSONObject().put("date", p.date).put("ms", p.ms)) }
                j.put("daily", d)
                items.put(j)
            }
            o.put("items", items)
            respondJson(writer, o.toString())
        } catch (e: Exception) {
            respondJson(writer, JSONObject()
                .put("ok", false)
                .put("granted", com.yufanpin.tvlauncher.data.UsageStatsStore.isGranted(context))
                .put("error", "读取失败：${e.message}").toString())
        }
    }

    private fun handleRunning(writer: BufferedWriter, query: Map<String, String>) {
        try {
            val cached = runningCache
            if (query["force"] != "1" && cached != null &&
                System.currentTimeMillis() - runningCacheAt < 5_000L) {
                respondJson(writer, cached)
                return
            }
            val result = RunningApps.toJson(RunningApps.snapshot(context)).toString()
            runningCache = result
            runningCacheAt = System.currentTimeMillis()
            respondJson(writer, result)
        } catch (e: Exception) {
            respondJson(writer, JSONObject().put("ok", false).put("error", "读取失败：${e.message}").toString())
        }
    }

    private fun handleRunningConfig(writer: BufferedWriter, body: String) {
        try {
            val j = JSONObject(body)
            if (j.has("enabled")) ConfigStore.runningLimitEnabled = j.optBoolean("enabled", false)
            if (j.has("max")) ConfigStore.maxRunningApps = j.optInt("max", 8)
            if (j.has("protected")) {
                val arr = j.optJSONArray("protected") ?: JSONArray()
                val set = mutableSetOf<String>()
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i, "")
                    if (p.isNotEmpty()) set.add(p)
                }
                ConfigStore.protectedApps = set
            }
            respondJson(writer, JSONObject()
                .put("ok", true)
                .put("enabled", ConfigStore.runningLimitEnabled)
                .put("max", ConfigStore.maxRunningApps)
                .put("protected", JSONArray(ConfigStore.protectedApps)).toString())
        } catch (e: Exception) {
            respondJson(writer, JSONObject().put("ok", false).put("error", "保存失败：${e.message}").toString(), 400)
        }
    }

    private fun handleRunningKill(writer: BufferedWriter, body: String) {
        try {
            val pkg = JSONObject(body).optString("pkg", "")
            val (ok, msg) = RunningApps.kill(pkg)
            respondJson(writer, JSONObject().put("ok", ok).put("result", msg).toString())
        } catch (e: Exception) {
            respondJson(writer, JSONObject().put("ok", false).put("result", "停止失败：${e.message}").toString(), 400)
        }
    }

    private fun handlePermissions(writer: BufferedWriter) {
        val o = JSONObject()
        o.put("root", RootHelper.isRootAvailable())
        o.put("systemApp", RootHelper.isSystemApp(context))
        o.put("defaultHome", RootHelper.isDefaultHome(context))
        o.put("package", context.packageName)
        respondJson(writer, o.toString())
    }

    private fun handleStorage(writer: BufferedWriter) {
        val o = JSONObject()
        try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val mi = ActivityManager.MemoryInfo()
            am.getMemoryInfo(mi)
            o.put("memTotal", mi.totalMem)
            o.put("memAvail", mi.availMem)
            o.put("memLow", mi.lowMemory)
            // 内部存储：优先取共享存储，失败回退到数据分区
            val stat = try {
                StatFs(Environment.getExternalStorageDirectory().path)
            } catch (_: Exception) {
                StatFs(Environment.getDataDirectory().path)
            }
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                o.put("diskTotal", stat.totalBytes)
                o.put("diskAvail", stat.availableBytes)
            } else {
                @Suppress("DEPRECATION")
                o.put("diskTotal", stat.totalBytes.toLong() * stat.blockSize.toLong())
                @Suppress("DEPRECATION")
                o.put("diskAvail", stat.availableBlocks.toLong() * stat.blockSize.toLong())
            }
            o.put("ok", true)
        } catch (e: Exception) {
            o.put("ok", false)
            o.put("error", e.message ?: "读取失败")
        }
        respondJson(writer, o.toString())
    }

    /** 单引号安全转义，供 su shell 使用 */
    private fun shQuote(p: String): String = "'" + p.replace("'", "'\\''") + "'"

    private fun handleFiles(writer: BufferedWriter, query: Map<String, String>) {
        val o = JSONObject()
        try {
            var path = (query["path"] ?: "").trim()
            if (path.isEmpty()) path = "/sdcard"
            if (!path.startsWith("/")) path = "/$path"
            while (path.length > 1 && path.endsWith("/")) path = path.dropLast(1)
            val dirs = mutableListOf<String>()
            val files = mutableListOf<String>()
            var errText = ""
            if (RootHelper.isRootAvailable()) {
                // ls -ap：目录名带尾部斜杠，能可靠区分目录与文件（不受文件名含空格影响）
                val rawOut = RootHelper.runRoot("ls -ap ${shQuote(path)} 2>/dev/null")
                // runRoot 在无输出时会返回占位文案，不能当成目录条目
                val out = if (rawOut.startsWith("执行完成") || rawOut.startsWith("执行失败")) "" else rawOut
                if (out.contains("No such file", true) || out.contains("Not a directory", true)) {
                    errText = "目录不存在"
                } else if (out.contains("Permission denied", true)) {
                    errText = "没有读取权限"
                } else if (out.startsWith("执行失败")) {
                    errText = out
                }
                out.split('\n').forEach { raw ->
                    val t = raw.trim()
                    if (t.isEmpty() || t == "./" || t == "../") return@forEach
                    if (t.startsWith("ls:") || t.contains("No such file") || t.contains("Permission denied")) return@forEach
                    if (t.endsWith("/")) dirs.add(t.dropLast(1)) else files.add(t)
                }
            } else {
                val f = File(path)
                if (!f.exists()) errText = "目录不存在" else if (!f.isDirectory) errText = "该路径不是目录"
                else f.listFiles()?.forEach { c -> if (c.isDirectory) dirs.add(c.name) else files.add(c.name) }
            }
            val limit = 800
            if (errText.isEmpty() && dirs.isEmpty() && files.isEmpty()) {
                // 空目录与「不存在/无权限」在 ls 输出上无法区分，用 test -d 明确判定
                if (RootHelper.isRootAvailable()) {
                    val chk = RootHelper.runRoot("test -d ${shQuote(path)} && echo DIR_OK || echo DIR_NO")
                    if (!chk.contains("DIR_OK")) errText = "目录不存在或无法访问"
                } else if (!File(path).exists()) {
                    errText = "目录不存在或无法访问"
                }
            }
            val truncated = dirs.size + files.size > limit
            val dirsOut = dirs.sortedBy { it.lowercase() }.take(limit)
            val filesOut = files.sortedBy { it.lowercase() }.take(maxOf(0, limit - dirsOut.size))
            val arrD = JSONArray(); dirsOut.forEach { arrD.put(it) }
            val arrF = JSONArray(); filesOut.forEach { arrF.put(it) }
            if (errText.isNotEmpty() && dirsOut.isEmpty() && filesOut.isEmpty()) {
                o.put("ok", false).put("error", errText).put("path", path)
            } else {
                o.put("ok", true)
                o.put("path", path)
                o.put("parent", if (path == "/") "/" else path.substringBeforeLast('/', "/").ifEmpty { "/" })
                o.put("dirs", arrD)
                o.put("files", arrF)
                o.put("truncated", truncated)
            }
        } catch (e: Exception) {
            o.put("ok", false).put("error", e.message ?: "读取失败")
        }
        respondJson(writer, o.toString())
    }

    /** 判断路径是否落在模拟器与电脑共享的挂载点上（该驱动只允许删文件与一级空目录） */
    private fun sharedMountHint(target: String): String = try {
        // /sdcard 是软链接，需先解析成真实路径才能与挂载点前缀匹配
        val real = try { File(target).canonicalPath } catch (_: Exception) { target }
        val hit = File("/proc/mounts").readLines().any { line ->
            val p = line.split(' ')
            if (p.size < 4 || !line.contains("mumuvmmsf")) return@any false
            val mp = p[1].trimEnd('/')
            mp.isNotEmpty() && (real == mp || real.startsWith("$mp/") || target == mp || target.startsWith("$mp/"))
        }
        if (hit) "（该目录位于模拟器与电脑共享的文件夹，文件夹本身只能在电脑端删除）" else ""
    } catch (_: Exception) {
        ""
    }

    private fun handleDelete(writer: BufferedWriter, body: String) {
        val o = JSONObject()
        try {
            var target = JSONObject(body).optString("path", "").trim()
            if (target.isEmpty()) {
                respondJson(writer, o.put("ok", false).put("result", "缺少要删除的路径").toString()); return
            }
            if (!target.startsWith("/")) target = "/$target"
            while (target.length > 1 && target.endsWith("/")) target = target.dropLast(1)
            val segs = target.split('/').filter { it.isNotEmpty() }
            // 安全护栏：只允许删除二级及更深的条目，根目录与 /sdcard、/data、/system 等一级目录不可删
            if (segs.size < 2) {
                respondJson(writer, o.put("ok", false)
                    .put("result", "出于安全考虑，不允许删除根目录或一级系统目录（当前：$target）").toString()); return
            }
            // 关键：拦截 ".." 路径段。否则 /sdcard/../system 之类的路径段数≥2 能绕过上面的护栏，
            // 实际执行 rm -rf 时会解析成 /system，把系统分区或任意目录删掉
            if (segs.any { it == ".." }) {
                respondJson(writer, o.put("ok", false)
                    .put("result", "路径中不允许包含 .. （当前：$target）").toString()); return
            }
            // 解析后的真实路径再做一次校验，防止符号链接或编码绕过
            val canonical = try { java.io.File(target).canonicalPath } catch (_: Exception) { target }
            if (canonical != target) {
                respondJson(writer, o.put("ok", false)
                    .put("result", "路径解析后发生变化，已拒绝（$target → $canonical）").toString()); return
            }
            if (target.contains("/data/data/${context.packageName}")) {
                respondJson(writer, o.put("ok", false)
                    .put("result", "不允许删除桌面应用自身的数据目录").toString()); return
            }
            val result = if (RootHelper.isRootAvailable()) {
                val check = RootHelper.runRoot("test -e ${shQuote(target)} && echo EXIST || echo MISSING")
                if (!check.contains("EXIST")) {
                    "目标不存在：$target"
                } else {
                    RootHelper.runRoot("rm -rf ${shQuote(target)}")
                    // 以文件系统真实状态复核，不依赖命令回显
                    val after = RootHelper.runRoot("test -e ${shQuote(target)} && echo STILL || echo GONE")
                    if (after.contains("GONE")) {
                        "已删除 $target"
                    } else {
                        val left = RootHelper.runRoot("ls -A ${shQuote(target)} 2>/dev/null")
                        val emptied = left.startsWith("执行完成") || left.isEmpty()
                        val hint = sharedMountHint(target)
                        "删除失败：$target 仍然存在" +
                            (if (hint.isNotEmpty()) hint else "（可能被系统占用或权限不足）") +
                            (if (emptied) "，但其中的内容已清空" else "")
                    }
                }
            } else {
                val f = File(target)
                when {
                    !f.exists() -> "目标不存在：$target"
                    f.delete() -> "已删除 $target"
                    else -> "删除失败：权限不足（该路径需要 root）"
                }
            }
            o.put("ok", result.startsWith("已删除"))
            o.put("result", result)
        } catch (e: Exception) {
            o.put("ok", false).put("result", "删除异常：${e.message}")
        }
        respondJson(writer, o.toString())
    }

    /** 统一安装入口：接收单个 APK 入队，返回任务 ID。单个与多个共用此接口，服务端串行安装 */
    private fun handleBatchInstall(writer: BufferedWriter, bytes: ByteArray, query: Map<String, String>) {
        val o = JSONObject()
        try {
            if (bytes.isEmpty()) {
                o.put("ok", false).put("result", "APK 文件为空")
                respondJson(writer, o.toString()); return
            }
            val name = (query["name"] ?: "upload.apk")
            // 安装桌面自身会杀掉后台服务进程、中断整个安装队列，
            // 且覆盖安装后用旧签名无法回滚。引导用户手动更新
            if (name.contains(context.packageName, ignoreCase = true) ||
                name.contains("tvlauncher", ignoreCase = true)) {
                o.put("ok", false).put("result", "桌面应用自身不支持在此安装（会中断安装队列），请手动更新")
                respondJson(writer, o.toString()); return
            }
            val id = InstallQueue.enqueue(context, name, bytes)
            o.put("ok", true).put("id", id).put("name", name)
        } catch (e: Exception) {
            o.put("ok", false).put("result", "入队失败：${e.message}")
        }
        respondJson(writer, o.toString())
    }

    /** 批量安装进度查询 */
    private fun handleInstallStatus(writer: BufferedWriter, query: Map<String, String>) {
        try {
            val o = JSONObject()
                .put("tasks", InstallQueue.snapshot())
                .put("root", RootHelper.isRootAvailable())
            respondJson(writer, o.toString())
        } catch (e: Exception) {
            respondJson(writer, JSONObject().put("error", e.message).toString())
        }
    }

    private fun handleUpload(writer: BufferedWriter, bytes: ByteArray, query: Map<String, String>) {
        val o = JSONObject()
        try {
            var rawPath = (query["path"] ?: "").trim()
            if (rawPath.isBlank()) {
                o.put("ok", false).put("result", "目标目录不能为空")
                respondJson(writer, o.toString()); return
            }
            if (bytes.isEmpty()) {
                o.put("ok", false).put("result", "文件为空")
                respondJson(writer, o.toString()); return
            }
            while (rawPath.length > 1 && rawPath.endsWith("/")) rawPath = rawPath.dropLast(1)
            // 保留中文与空格，只替换路径分隔符和控制字符
            val name = (query["name"] ?: "upload.bin")
                .replace('/', '_').replace('\\', '_')
                .filter { it.code >= 32 }
                .ifBlank { "upload.bin" }
            val dir = File(context.cacheDir, "incoming")
            if (!dir.exists()) dir.mkdirs()
            val tmp = File(dir, "up_${System.currentTimeMillis()}_${name.replace(" ", "_")}")
            tmp.writeBytes(bytes)
            val destPath = "$rawPath/$name"
            val result = if (RootHelper.isRootAvailable()) {
                val out = RootHelper.runRoot(
                    "mkdir -p ${shQuote(rawPath)} && cp ${shQuote(tmp.absolutePath)} ${shQuote(destPath)} " +
                        "&& chmod 0644 ${shQuote(destPath)}"
                )
                val failed = out.contains("No such", true) || out.contains("Permission denied", true) ||
                    out.contains("Not a directory", true) || out.startsWith("执行失败")
                if (failed) "上传失败：$out" else "已上传到 $destPath"
            } else {
                val dest = File(Environment.getExternalStorageDirectory(), "Download/$name")
                try {
                    tmp.copyTo(dest, overwrite = true)
                    "设备未 root，已保存到公共下载目录：${dest.absolutePath}（目标目录需 root 才能写入）"
                } catch (e: Exception) {
                    "上传失败：${e.message}"
                }
            }
            try { tmp.delete() } catch (_: Exception) {}
            o.put("ok", result.contains("已上传") || result.contains("已保存"))
            o.put("result", result)
            o.put("path", destPath)
        } catch (e: Exception) {
            o.put("ok", false).put("result", "上传异常：${e.message}")
        }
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
                                // 卸载后从桌面收藏位中移除，否则桌面仍会显示这个已卸载的应用
                                val favs = ConfigStore.favorites
                                if (favs.contains(pkg)) {
                                    ConfigStore.favorites = favs.filter { it != pkg }
                                }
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

    /**
     * 远程打开应用：从 Web 后台把指定包名的应用拉到前台。
     * 复用 AppRepository.launchIntentFor（LAUNCHER 优先、回退 LEANBACK），
     * 覆盖只有电视入口的应用；无需 root，比 am start 指定 Activity 更准确。
     */
    private fun handleOpen(writer: BufferedWriter, body: String) {
        var result = "已下发打开指令"
        var ok = true
        try {
            val j = JSONObject(body)
            val pkg = j.optString("pkg", "")
            if (pkg.isEmpty()) {
                respondJson(writer, "{\"ok\":false,\"result\":\"缺少包名\"}", 400); return
            }
            if (pkg == context.packageName) {
                respondJson(writer, "{\"ok\":false,\"result\":\"桌面自身无需打开\"}", 400); return
            }
            if (!AppRepository.isAvailable(context, pkg)) {
                respondJson(writer, "{\"ok\":false,\"result\":\"应用不可用或未安装\"}", 400); return
            }
            val intent = AppRepository.launchIntentFor(context, pkg)
            if (intent == null) {
                respondJson(writer, "{\"ok\":false,\"result\":\"该应用没有可启动入口\"}", 400); return
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (e: Exception) {
            ok = false
            result = "打开失败：${e.message}"
        }
        respondJson(writer, JSONObject().put("ok", ok).put("result", result).toString(), if (ok) 200 else 400)
    }

    /** Web 后台终端：执行命令并返回输出 */
    private fun handleShell(writer: BufferedWriter, body: String) {
        try {
            val j = JSONObject(body)
            val cmd = j.optString("cmd", "")
            // 前端可指定超时（毫秒），上限 5 分钟，防止一条命令永久占用
            val timeout = j.optLong("timeout", 30_000L).coerceIn(1_000L, 300_000L)
            val r = ShellRunner.execute(cmd, timeout)
            val o = JSONObject()
                .put("output", r.output)
                .put("exit", r.exitCode)
                .put("timedOut", r.timedOut)
                .put("denied", r.denied)
                .put("cwd", r.cwd)
            respondJson(writer, o.toString())
        } catch (e: Exception) {
            respondJson(writer, JSONObject().put("output", "请求解析失败：${e.message}").put("exit", -1).toString())
        }
    }

    private fun handleLogs(writer: BufferedWriter, socket: Socket, query: Map<String, String>) {
        val type = query["type"] ?: "system"
        var unsubscribe: (() -> Unit)? = null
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
            // 使用 LogHub：全局共享同一个 logcat/dmesg 进程，
            // 多个标签页不会各自起进程；订阅者全部离开后进程自动回收
            unsubscribe = if (type == "kernel") {
                LogHub.subscribeKernel { line -> send(line) }
            } else {
                LogHub.subscribeSystem { line -> send(line) }
            }
            // 保持连接直到客户端断开。
            // 断开检测靠"读"：浏览器关闭 EventSource 时是优雅关闭(发 FIN)，
            // 此时写仍可能成功（缓冲区未满），而读会返回 -1（EOF）。
            // 只靠 available() 判断永远发现不了断开，线程会一直挂着造成泄漏。
            try { socket.soTimeout = 2_000 } catch (_: Exception) {}
            var lastBeat = System.currentTimeMillis()
            while (!socket.isClosed) {
                var closed = false
                try {
                    val b = socket.inputStream.read()
                    if (b == -1) closed = true   // EOF：客户端已关闭连接
                } catch (e: java.net.SocketTimeoutException) {
                    // 2 秒内无数据，属正常情况，继续
                } catch (_: Exception) {
                    closed = true
                }
                if (closed) break
                val now = System.currentTimeMillis()
                if (now - lastBeat >= 15_000L) {
                    lastBeat = now
                    try {
                        writer.write(": ping\n\n")
                        writer.flush()
                    } catch (_: Exception) { break }
                }
            }
        } catch (e: Exception) {
            try { socket.close() } catch (_: Exception) {}
        } finally {
            // 关键：客户端断开后必须取消订阅，
            // 否则会一直占用 LogHub 的日志流（订阅者不释放则进程不回收）
            try { unsubscribe?.invoke() } catch (_: Exception) {}
        }
    }

    private fun respondHtml(writer: BufferedWriter) {
        val html = WebPage.HTML
        writer.write("HTTP/1.1 200 OK\r\n")
        writer.write("Content-Type: text/html; charset=UTF-8\r\n")
        writer.write("Content-Length: ${html.toByteArray(Charsets.UTF_8).size}\r\n")
        // 禁止缓存：后台页面随应用版本更新，缓存旧页面会导致用户看到过期功能
        // （例如安装进度条不刷新），强制每次都取最新
        writer.write("Cache-Control: no-store, no-cache, must-revalidate\r\n")
        writer.write("Pragma: no-cache\r\n")
        writer.write("Expires: 0\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.write(html)
        writer.flush()
    }

    private fun respondJson(writer: BufferedWriter, json: String, code: Int = 200) {
        val reason = if (code == 200) "OK" else if (code == 401) "Unauthorized" else "Error"
        writer.write("HTTP/1.1 $code $reason\r\n")
        writer.write("Content-Type: application/json; charset=UTF-8\r\n")
        writer.write("Content-Length: ${json.toByteArray(Charsets.UTF_8).size}\r\n")
        // 接口一律不缓存，避免轮询进度时读到旧状态
        writer.write("Cache-Control: no-store, no-cache, must-revalidate\r\n")
        writer.write("Connection: close\r\n\r\n")
        writer.write(json)
        writer.flush()
    }

    fun broadcastRefresh() {
        RefreshBus.emit()
    }
}
