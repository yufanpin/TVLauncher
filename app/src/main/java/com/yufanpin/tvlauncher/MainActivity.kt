package com.yufanpin.tvlauncher

import android.Manifest
import android.app.Dialog
import android.content.Intent
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.yufanpin.tvlauncher.data.AppInfo
import com.yufanpin.tvlauncher.data.AppRepository
import com.yufanpin.tvlauncher.data.ConfigStore
import com.yufanpin.tvlauncher.server.LocalServerService
import com.yufanpin.tvlauncher.server.RefreshBus
import com.yufanpin.tvlauncher.weather.WeatherRepository
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var appsContainer: LinearLayout
    private lateinit var appsScroll: android.widget.HorizontalScrollView
    private lateinit var settingsBtn: TextView
    private val appItems = mutableListOf<View>()
    private val appViews = mutableMapOf<String, View>()
    private var appsDialog: Dialog? = null
    private var iconSizeDp = 168
    private var labelSizeSp = 21f
    private lateinit var weatherTemp: TextView
    private lateinit var weatherDesc: TextView
    private lateinit var weatherCity: TextView
    private lateinit var forecastRow: LinearLayout
    private lateinit var timeText: TextView
    private lateinit var pairCodeText: TextView
    private lateinit var ipText: TextView
    private lateinit var infoRow: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    /** 应用列表加载序号：后台加载完成后若已有更新的一次，丢弃旧结果 */
    private var loadSeq = 0
    /** 当前桌面行已渲染的包名（避免快速路径与完整路径重复重建） */
    private var currentRowPkgs: List<String> = emptyList()
    /**
     * 「全部应用」面板数据缓存：包名 → (应用信息, 图标)。
     * 后台全量枚举时一并填充，面板打开时直接复用，
     * 避免每按一次下键就遍历 65 个包做跨进程 IPC（这是面板打开慢的根因）。
     */
    private data class AppCache(val info: AppInfo, val icon: android.graphics.drawable.Drawable?)
    @Volatile private var allAppsCache: Map<String, AppCache> = emptyMap()
    private val clockRunnable = object : Runnable {
        override fun run() {
            val now = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
            timeText.text = now
            handler.postDelayed(this, 30_000)
        }
    }
    private val weatherRunnable = object : Runnable {
        override fun run() { loadWeather() }
    }
    /** 天气连续失败次数，用于退避重试 */
    private var weatherRetry = 0
    /** 是否已经拿到过天气数据（决定是否显示"获取中"占位，避免每次刷新都闪一下） */
    private var hasWeatherData = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ConfigStore.init(applicationContext)
        // 开机无缝：主题 windowBackground 已是壁纸（决定系统启动窗口的样子），
        // 这里再声明 FLAG_SHOW_WALLPAPER 让窗口 surface 出现前系统壁纸也继续垫底
        window.setFlags(
            android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER,
            android.view.WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER
        )
        setContentView(buildUI())
        // 耗时初始化（枚举应用、加载图标、天气、起服务）全部挪到首帧之后执行，
        // 缩短「窗口已出现、内容还没画出」的空窗期，开机不再黑屏一段
        window.decorView.post {
            requestPermissionsIfNeeded()
            LocalServerService.start(this)
            clockRunnable.run()
            loadApps()
            generatePairCodeIfNeeded()
            showLocalIp()
            RefreshBus.setListener { handler.post { loadApps(); applyAdminInfoVisibility() } }
            RefreshBus.setWeatherListener { handler.post { loadWeather() } }
            watchNetwork()
            weatherRunnable.run()
            applyAdminInfoVisibility()
        }
    }

    override fun onStart() {
        super.onStart()
        // Android 8+ 对后台静态广播有限制（实测该 ROM 直接拦截 PACKAGE_* 广播），
        // 因此桌面在前台时动态注册；回前台时 onResume 还会主动 loadApps()，
        // 覆盖后台期间错过的任何安装/卸载事件
        val filter = android.content.IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(packageChangeReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                registerReceiver(packageChangeReceiver, filter)
            }
        } catch (_: Exception) {}
    }

    override fun onStop() {
        try { unregisterReceiver(packageChangeReceiver) } catch (_: Exception) {}
        super.onStop()
    }

    private val packageChangeReceiver = PackageChangeReceiver()

    override fun onDestroy() {
        appsDialog?.dismiss()
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(weatherRunnable)
        // 必须注销网络回调：否则回调持有已销毁的 Activity，网络恢复时会对它操作 UI
        unregisterNetworkCallback()
        RefreshBus.clearListener()
        RefreshBus.clearWeatherListener()
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        loadApps()
    }

    /**
     * 桌面是 HOME，按返回键绝不退出自己——否则会暴露下方应用栈或落到系统的
     * 「最近任务 / 清理后台」界面。这里把返回键改为“回到桌面首页”：清焦点并重新定位。
     */
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // 不调用 super，桌面 task 始终保留在前台
        appsContainer.removeAllViews()
        loadApps()
        Toast.makeText(this, "已在桌面首页", Toast.LENGTH_SHORT).show()
    }

    /** 遥控器菜单键：临时呼出后台地址与配对码，数秒后自动收起 */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            if (!::infoRow.isInitialized) return true
            if (ConfigStore.showAdminInfo) return true
            infoRow.visibility = View.VISIBLE
            infoRow.animate().alpha(1f).setDuration(160).start()
            handler.removeCallbacks(hideInfoRunnable)
            handler.postDelayed(hideInfoRunnable, 6000)
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private val hideInfoRunnable = Runnable {
        if (!::infoRow.isInitialized) return@Runnable
        if (ConfigStore.showAdminInfo) return@Runnable
        infoRow.animate().alpha(0f).setDuration(300).withEndAction {
            if (!ConfigStore.showAdminInfo) infoRow.visibility = View.GONE
        }.start()
    }

    /** 常显开关由后台控制；关闭时桌面不占位，菜单键可临时呼出 */
    private fun applyAdminInfoVisibility() {
        if (::infoRow.isInitialized) {
            if (ConfigStore.showAdminInfo) {
                infoRow.animate().alpha(1f).setDuration(150).start()
                infoRow.visibility = View.VISIBLE
            } else {
                handler.removeCallbacks(hideInfoRunnable)
                infoRow.visibility = View.GONE
            }
        }
        if (::settingsBtn.isInitialized) {
            settingsBtn.visibility = if (ConfigStore.showSettingsButton) View.VISIBLE else View.GONE
        }
    }

    private fun requestPermissionsIfNeeded() {
        val perms = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (perms.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, perms.toTypedArray(), 1)
        }
    }

    private fun buildUI(): View {
        // 按屏幕高度自适应：模拟器 900px 高只有约 545dp，电视 1080p 有 720dp
        val screenHdp = resources.displayMetrics.heightPixels / resources.displayMetrics.density
        when {
            screenHdp >= 700 -> { iconSizeDp = 168; labelSizeSp = 21f }
            screenHdp >= 620 -> { iconSizeDp = 148; labelSizeSp = 19f }
            else -> { iconSizeDp = 124; labelSizeSp = 17f }
        }
        // 根布局保持透明：壁纸由窗口背景（主题 windowBackground）提供，
        // 不再在本层解码第二份 1920×1080 位图，省一次 UI 线程解码与一层 alpha 合成
        val root = FrameLayout(this)
        root.addView(View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            // 约 8% 黑色遮罩，复现原先壁纸 0.92 alpha 的观感（像素差 ≤1/255，肉眼无差）
            setBackgroundColor(Color.argb(20, 0, 0, 0))
        })

        // 内容层
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(72), dp(40), dp(72), dp(64))
        }

        // 顶部状态栏
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val brand = TextView(this).apply {
            text = "客厅电视"
            textSize = 28f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        val spacer = View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) }
        timeText = TextView(this).apply {
            text = "--:--"
            textSize = 26f
            setTextColor(Color.WHITE)
        }
        settingsBtn = TextView(this).apply {
            text = "设置"
            textSize = 19f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            // 药丸背景自绘胶囊形；关闭系统默认焦点高亮（小圆角矩形），
            // 否则遥控器一聚焦，系统会在药丸上叠加一个方框形高亮
            background = PillDrawable(Color.argb(76, 255, 255, 255))
            if (android.os.Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false)
            setPadding(dp(26), dp(9), dp(26), dp(9))
            isFocusable = true
            isClickable = true
            setOnClickListener {
                val i = Intent(Settings.ACTION_SETTINGS)
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
            }
            setOnFocusChangeListener { v, hasFocus ->
                (v.background as? PillDrawable)?.setFill(if (hasFocus) Color.WHITE else Color.argb(76, 255, 255, 255))
                setTextColor(if (hasFocus) Color.rgb(18, 20, 26) else Color.WHITE)
                // 不做放大动画：按钮右缘贴着 content 右边界，放大后右半圆帽会被
                // 父容器裁成平头，药丸看起来就像缺了一角的多边形
            }
            setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val back = appViews[ConfigStore.lastFocusedPkg] ?: appItems.firstOrNull()
                    back?.requestFocus()
                    true
                } else false
            }
        }
        topBar.addView(brand)
        topBar.addView(spacer)
        topBar.addView(timeText)
        topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(24), 1) })
        topBar.addView(settingsBtn)
        content.addView(topBar)

        // 天气卡片：左侧当前天气，右侧 5 天预报；整体只展示，不参与遥控器焦点
        val weatherCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
            background = GradientDrawable().apply {
                setColor(Color.argb(112, 12, 15, 21))
                cornerRadius = dp(26).toFloat()
                setStroke(dp(1), Color.argb(58, 255, 255, 255))
            }
            clipToOutline = true
            setPadding(dp(36), dp(24), dp(36), dp(24))
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, dp(26).toFloat())
                }
            }
            isFocusable = false
            isFocusableInTouchMode = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        val nowBlock = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val weatherRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weatherTemp = TextView(this).apply {
            text = "--°C"
            textSize = 82f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.NORMAL)
            setShadowLayer(10f, 0f, 3f, Color.argb(130, 0, 0, 0))
        }
        weatherDesc = TextView(this).apply {
            text = "获取中…"
            textSize = 30f
            setTextColor(Color.rgb(240, 240, 245))
            setShadowLayer(8f, 0f, 2f, Color.argb(120, 0, 0, 0))
            setPadding(dp(18), 0, 0, 0)
        }
        weatherRow.addView(weatherTemp)
        weatherRow.addView(weatherDesc)
        weatherCity = TextView(this).apply {
            text = ""
            textSize = 23f
            setTextColor(Color.argb(225, 244, 247, 252))
            setShadowLayer(8f, 0f, 2f, Color.argb(110, 0, 0, 0))
        }
        nowBlock.addView(weatherRow)
        nowBlock.addView(weatherCity)
        weatherCard.addView(nowBlock)
        weatherCard.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        forecastRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        }
        weatherCard.addView(forecastRow)
        content.addView(weatherCard)

        // 弹性空间
        content.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        })

        // 应用横向列表
        appsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            gravity = Gravity.BOTTOM
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        appsScroll = HorizontalScrollViewCompat(this).apply {
            addView(appsContainer)
            isHorizontalScrollBarEnabled = false
            clipChildren = false
            clipToPadding = false
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        // 应用行外层：左右两端做渐隐遮罩，避免滚动时半截图标露出硬边
        val rowHeight = dp(iconSizeDp + 116)
        val appsRow = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, rowHeight
            ).apply { topMargin = dp(10) }
            clipChildren = false
        }
        appsRow.addView(appsScroll)
        content.addView(appsRow)

        // 底部提示行
        infoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(20) }
        }
        ipText = TextView(this).apply {
            text = "管理后台: 获取IP中…"
            textSize = 16f
            setTextColor(Color.argb(180, 210, 215, 225))
        }
        pairCodeText = TextView(this).apply {
            text = "配对码: ------"
            textSize = 16f
            setTextColor(Color.rgb(245, 166, 35))
            setPadding(dp(24), 0, 0, 0)
        }
        infoRow.addView(ipText)
        infoRow.addView(pairCodeText)

        root.addView(content)
        // 底部信息固定在屏幕底部，独立于内容流，避免被应用列表挤出屏幕
        val infoParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            leftMargin = dp(72)
            bottomMargin = dp(16)
        }
        infoRow.layoutParams = infoParams
        infoRow.setBackgroundColor(Color.argb(120, 6, 7, 10))
        infoRow.setPadding(dp(12), dp(4), dp(12), dp(4))
        root.addView(infoRow)
        return root
    }

    private inner class HorizontalScrollViewCompat(ctx: android.content.Context) : android.widget.HorizontalScrollView(ctx) {
        // 禁用系统在焦点变化时的自动滚动（requestRectangleOnScreen 触发），
        // 否则每次切换焦点整行应用都会跟着平移；滚动只由 scrollItemIntoView 按需执行
        override fun requestChildRectangleOnScreen(
            child: View,
            rectangle: android.graphics.Rect,
            immediate: Boolean
        ): Boolean = false
        // 方向键/翻页键交给焦点系统处理，禁止 HorizontalScrollView 自带的箭头滚动
        private val blockedKeys = intArrayOf(
            android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_DPAD_RIGHT,
            android.view.KeyEvent.KEYCODE_PAGE_UP, android.view.KeyEvent.KEYCODE_PAGE_DOWN,
            android.view.KeyEvent.KEYCODE_HOME, android.view.KeyEvent.KEYCODE_MOVE_END,
            android.view.KeyEvent.KEYCODE_SPACE
        )
        private fun blocked(keyCode: Int) = blockedKeys.contains(keyCode)
        override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
            if (blocked(keyCode)) return false
            return super.onKeyDown(keyCode, event)
        }
        override fun onKeyUp(keyCode: Int, event: android.view.KeyEvent?): Boolean {
            if (blocked(keyCode)) return false
            return super.onKeyUp(keyCode, event)
        }
    }

    private fun roundedBg(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius.toFloat() }

    /** 标准胶囊（药丸）形背景：绘制半径恒取高度一半，任何尺寸下都是标准胶囊形 */
    private class PillDrawable(fillColor: Int) : android.graphics.drawable.Drawable() {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
        fun setFill(color: Int) { paint.color = color; invalidateSelf() }
        override fun draw(canvas: android.graphics.Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val r = minOf(b.width(), b.height()) / 2f
            canvas.drawRoundRect(
                b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), r, r, paint
            )
        }
        override fun setAlpha(alpha: Int) { paint.alpha = alpha }
        override fun setColorFilter(cf: android.graphics.ColorFilter?) { paint.colorFilter = cf }
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        // 轮廓必须同为胶囊形：系统焦点高亮/阴影按 outline 取形，
        // 默认 Drawable 轮廓是矩形，会盖出切角方框
        override fun getOutline(outline: android.graphics.Outline) {
            val b = bounds
            if (b.isEmpty) return
            val r = minOf(b.width(), b.height()) / 2f
            outline.setRoundRect(b.left, b.top, b.right, b.bottom, r)
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun loadWeather() {
        // Activity 已销毁时不要操作 UI（网络回调、定时器都可能在此之后才回调）
        if (isFinishing || isDestroyed) return
        // ── 缓存策略 ──
        // <12h：秒显缓存并后台刷新；>1天且有网：不显示旧缓存，等新数据；
        // >1天且没网：显示缓存中日期匹配的条目并标注"仅供参考"。
        val cached = WeatherRepository.loadCached()
        val ageMs = if (cached != null && cached.cachedAt > 0)
            System.currentTimeMillis() - cached.cachedAt else Long.MAX_VALUE
        val fresh = ageMs < 12 * 60 * 60 * 1000L
        val networkOk = isNetworkAvailable()
        var shownFromCache = false

        if (!hasWeatherData && cached != null && (fresh || !networkOk)) {
            val upcoming = WeatherRepository.upcomingFrom(cached)
            if (upcoming.isNotEmpty()) {
                weatherTemp.text = cached.current.temperature
                // 桌面不显示"仅供参考"字样，过期提示只放在 Web 后台
                weatherDesc.text = cached.current.description
                weatherCity.text = cached.current.city
                renderForecast(upcoming)
                hasWeatherData = true
                shownFromCache = true
            }
        }

        // 旧缓存 + 有网：主动清掉占位，让用户明确看到"获取中"而不是误导性旧数据
        if (!shownFromCache && !hasWeatherData && !fresh && networkOk) {
            weatherTemp.text = "--°C"
            weatherDesc.text = "获取中…"
        }

        // 没网时不再发请求，保留上面的显示（秒显缓存或无数据），稍后重试
        if (!networkOk) {
            if (!hasWeatherData) {
                weatherTemp.text = "--°C"
                weatherDesc.text = "等待网络…"
            }
            scheduleWeather(20_000L)
            return
        }
        if (!hasWeatherData) {
            weatherTemp.text = "--°C"
            weatherDesc.text = "获取中…"
        }
        lifecycleScope.launch {
            val bundle = WeatherRepository.fetchBundle()
            if (bundle.success) {
                weatherRetry = 0
                hasWeatherData = true
                WeatherRepository.saveCached(bundle)
                weatherTemp.text = bundle.current.temperature
                weatherDesc.text = bundle.current.description
                weatherCity.text = bundle.current.city
                renderForecast(bundle.daily.take(5))
                scheduleWeather(600_000L)   // 10 分钟刷新一次
            } else {
                weatherRetry = (weatherRetry + 1).coerceAtMost(5)
                // 指数退避 10s → 20s → 40s → 60s → 60s，最迟 1 分钟恢复
                val delay = (10_000L shl (weatherRetry - 1)).coerceAtMost(60_000L)
                // 链路"看似可用"但外网不通时（如开机网络未就绪），
                // 也要回退到按日期匹配的旧缓存，而不是留给用户"天气暂不可用"
                if (!shownFromCache && cached != null && !hasWeatherData) {
                    val upcoming = WeatherRepository.upcomingFrom(cached)
                    if (upcoming.isNotEmpty()) {
                        weatherTemp.text = cached.current.temperature
                        weatherDesc.text = cached.current.description
                        weatherCity.text = cached.current.city
                        renderForecast(upcoming)
                        hasWeatherData = true
                    }
                }
                if (!hasWeatherData) {
                    weatherTemp.text = "--°C"
                    weatherDesc.text = "天气暂不可用"
                }
                // 有缓存时保留上次数据，不显示错误文案
                scheduleWeather(delay)
            }
        }
    }

    /** 下一次天气刷新安排（毫秒） */
    private fun scheduleWeather(delayMs: Long) {
        handler.removeCallbacks(weatherRunnable)
        handler.postDelayed(weatherRunnable, delayMs)
    }

    /** 当前是否有可用的网络（只判断链路可用，不要求已通过联网校验） */
    private fun isNetworkAvailable(): Boolean {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            false
        }
    }

    /** 监听网络恢复：网络一可用就立刻拉一次天气，不必等退避计时器 */
    /** 网络回调引用：必须在 onDestroy 注销，否则回调持有已销毁的 Activity 并继续操作 UI */
    private var networkCallback: android.net.ConnectivityManager.NetworkCallback? = null

    private fun watchNetwork() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        try {
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: android.net.Network) {
                    handler.post {
                        // Activity 可能已销毁，此时不要再碰 UI
                        if (isFinishing || isDestroyed) return@post
                        if (!hasWeatherData || weatherRetry > 0) loadWeather()
                    }
                }
            }
            networkCallback = cb
            cm.registerDefaultNetworkCallback(cb)
        } catch (_: Exception) {}
    }

    /** 注销网络回调，避免泄漏与对已销毁 Activity 操作 UI */
    private fun unregisterNetworkCallback() {
        val cb = networkCallback ?: return
        networkCallback = null
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            cm.unregisterNetworkCallback(cb)
        } catch (_: Exception) {}
    }

    /** 5 天预报：星期 / 日期 / 天气 / 最高最低温 */
    private fun renderForecast(daily: List<com.yufanpin.tvlauncher.weather.DailyWeather>) {
        if (!::forecastRow.isInitialized) return
        forecastRow.removeAllViews()
        daily.take(5).forEach { d ->
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(dp(126), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    leftMargin = dp(8)
                }
                isFocusable = false
            }
            col.addView(TextView(this).apply {
                text = d.weekday
                textSize = 19f
                setTextColor(if (d.weekday == "今天") Color.rgb(245, 166, 35) else Color.argb(235, 235, 239, 246))
                setTypeface(typeface, Typeface.BOLD)
                setShadowLayer(8f, 0f, 2f, Color.argb(130, 0, 0, 0))
            })
            col.addView(TextView(this).apply {
                text = d.dateLabel
                textSize = 15f
                setTextColor(Color.argb(190, 215, 222, 232))
                setShadowLayer(8f, 0f, 2f, Color.argb(130, 0, 0, 0))
            })
            col.addView(TextView(this).apply {
                text = d.description
                textSize = 18f
                setTextColor(Color.WHITE)
                setShadowLayer(8f, 0f, 2f, Color.argb(130, 0, 0, 0))
                setPadding(0, dp(4), 0, dp(2))
            })
            col.addView(TextView(this).apply {
                text = "${d.max}° / ${d.min}°"
                textSize = 16f
                setTextColor(Color.argb(232, 236, 241, 250))
                setShadowLayer(8f, 0f, 2f, Color.argb(130, 0, 0, 0))
            })
            forecastRow.addView(col)
        }
    }

    private fun loadApps() {
        val lastFocused = ConfigStore.lastFocusedPkg
        // ── 快速路径 ──
        // 桌面行只需要收藏的 5 个应用。直接按包名解析（每个 1~2 次 IPC），
        // 不必等全量枚举（65 个包 × 查启动入口），首帧后几十毫秒就能把图标画出来。
        val favPkgs = ConfigStore.favorites.take(5)
        if (favPkgs.isNotEmpty()) {
            val pm = packageManager
            val quick = ArrayList<AppInfo>(favPkgs.size)
            val icons = HashMap<String, android.graphics.drawable.Drawable?>()
            val stale = mutableListOf<String>()
            val disabled = mutableListOf<String>()
            // 被隐藏的应用不应出现在桌面。完整路径已过滤 hidden，
            // 快速路径若不过滤会出现"先显示再消失"的闪烁
            val hidden = ConfigStore.hiddenApps
            for (pkg in favPkgs) {
                try {
                    if (hidden.contains(pkg)) continue
                    // 校验"是否仍然可用"：应用被卸载（pm uninstall -k 保留数据）后
                    // getApplicationInfo 仍能查到，只靠它判断会把已卸载的应用留在桌面上
                    if (!AppRepository.isAvailable(this, pkg)) {
                        // 区分两种情况：
                        // · 已被卸载 → 应用真的不存在了，收藏位一并移除
                        // · 只是被禁用 → 应用还在（可随时启用恢复），保留收藏位，只是不显示
                        if (AppRepository.isInstalled(this, pkg)) disabled.add(pkg) else stale.add(pkg)
                        continue
                    }
                    val ai = pm.getApplicationInfo(pkg, 0)
                    quick.add(
                        AppInfo(
                            pkg,
                            pm.getApplicationLabel(ai).toString(),
                            ai.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM != 0
                        )
                    )
                    icons[pkg] = try { pm.getApplicationIcon(pkg) } catch (_: Exception) { null }
                } catch (_: Exception) {
                    // 应用被卸载或不可查询，跳过，交给下面的全量路径兜底
                    stale.add(pkg)
                }
            }
            // 收藏的应用已被卸载：从收藏位移除，避免桌面一直显示残影
            if (stale.isNotEmpty()) {
                ConfigStore.favorites = ConfigStore.favorites.filter { it !in stale }
            }
            // 被禁用的应用保留收藏位（可随时启用恢复），只是暂时不在桌面显示
            if (disabled.isNotEmpty()) {
                android.util.Log.i("TVL", "desktop favorites disabled, hidden: $disabled")
            }
            if (quick.isNotEmpty()) renderAppsRow(quick, icons, lastFocused)
        }

        // ── 完整路径（后台）──
        // 全量枚举用于：校验收藏是否仍可启动、收藏全部失效时兜底取前 5、为「全部应用」面板预热。
        // 结果与当前已渲染的行一致时不再重建，避免无意义的二次渲染与焦点抖动。
        val hidden = ConfigStore.hiddenApps
        val favs = ConfigStore.favorites
        val seq = ++loadSeq
        Thread {
            val launchable = try {
                AppRepository.listApps(this).filter { it.packageName !in hidden }
            } catch (_: Exception) {
                emptyList()
            }
            var shown = favs.mapNotNull { pkg -> launchable.firstOrNull { it.packageName == pkg } }
            val mustWriteBack = shown.isEmpty()
            if (shown.isEmpty()) shown = launchable.take(5)
            // 一次性预取全部可启动应用的图标并填充缓存：面板打开时零 IPC 直达
            val cache = HashMap<String, AppCache>(launchable.size)
            val icons = HashMap<String, android.graphics.drawable.Drawable?>()
            launchable.forEach { a ->
                val icon = try { packageManager.getApplicationIcon(a.packageName) } catch (_: Exception) { null }
                cache[a.packageName] = AppCache(a, icon)
                if (shown.any { it.packageName == a.packageName }) icons[a.packageName] = icon
            }
            allAppsCache = cache
            handler.post {
                if (seq != loadSeq) return@post  // 已有更新的一次加载，丢弃本次结果
                if (mustWriteBack && shown.isNotEmpty()) {
                    ConfigStore.favorites = shown.map { it.packageName }
                }
                // 与快速路径渲染结果相同则不重建
                if (shown.map { it.packageName } != currentRowPkgs) {
                    renderAppsRow(shown, icons, lastFocused)
                }
            }
        }.apply { isDaemon = true }.start()
    }

    /** 在 UI 线程渲染桌面应用行（数据与图标已由后台线程准备好） */
    private fun renderAppsRow(
        shown: List<AppInfo>,
        icons: Map<String, android.graphics.drawable.Drawable?>,
        lastFocused: String?
    ) {
        currentRowPkgs = shown.map { it.packageName }
        appsContainer.removeAllViews()
        appItems.clear()
        appViews.clear()
        if (appsDialog?.isShowing == true) appsDialog?.dismiss()
        if (shown.isEmpty()) {
            appsContainer.addView(TextView(this).apply {
                text = "暂无应用"
                setTextColor(Color.WHITE)
                textSize = 24f
            })
            return
        }
        for (app in shown) {
            val item = buildAppItem(app, icons[app.packageName])
            appsContainer.addView(item)
            appItems.add(item)
            appViews[app.packageName] = item
        }
        appsContainer.post { centerAppsRow() }
        val target = appItems.getOrNull(shown.indexOfFirst { it.packageName == lastFocused })
            ?: appItems.firstOrNull() ?: return
        target.post {
            if (!target.hasFocus()) target.requestFocus()
            centerAppsRow()
        }
    }

    /** 统一的焦点视觉：白环 + 深色内衬 + 轻微放大上浮 */
    private fun applyFocusEffect(item: View, ring: GradientDrawable, border: android.graphics.drawable.LayerDrawable, plate: FrameLayout, name: TextView?, memoryPkg: String?) {
        item.setOnFocusChangeListener { v, hasFocus ->
            val scale = if (hasFocus) 1.06f else 1f
            v.animate().scaleX(scale).scaleY(scale)
                .translationY(if (hasFocus) -dp(4).toFloat() else 0f)
                .setDuration(150).setInterpolator(DecelerateInterpolator()).start()
            // 内衬逻辑保持原样：焦点时出现，非焦点透明
            ring.setColor(if (hasFocus) Color.argb(210, 10, 12, 16) else Color.TRANSPARENT)
            // 双层描边：深色外轮廓 + 白色内线，白线被深色夹住，在亮壁纸/白图标上都清晰
            val dark = border.getDrawable(0) as GradientDrawable
            val white = border.getDrawable(1) as GradientDrawable
            if (hasFocus) {
                dark.setStroke(dp(8), Color.argb(235, 8, 10, 14))
                white.setStroke(dp(4), Color.WHITE)
            } else {
                dark.setStroke(0, Color.TRANSPARENT)
                white.setStroke(0, Color.TRANSPARENT)
            }
            border.invalidateSelf()
            plate.invalidate()
            // 去掉 elevation，避免硬件加速下离屏 outline 裁剪掉描边顶部
            name?.setTextColor(if (hasFocus) Color.WHITE else Color.argb(225, 232, 236, 244))
            name?.setTypeface(null, if (hasFocus) Typeface.BOLD else Typeface.NORMAL)
            (name?.background as? GradientDrawable)?.setColor(
                if (hasFocus) Color.argb(160, 16, 18, 24) else Color.TRANSPARENT
            )
            if (hasFocus) {
                if (memoryPkg != null) ConfigStore.lastFocusedPkg = memoryPkg
                scrollItemIntoView(v)
            }
        }
    }

    private fun buildAppItem(app: AppInfo, icon: android.graphics.drawable.Drawable? = null): View {
        val item = object : LinearLayout(this) {
            // 焦点变化时系统会调用 requestRectangleOnScreen 请求把本视图滚入视野，
            // 导致整行平移；一律拒绝，滚动只由 scrollItemIntoView 按需执行
            override fun requestRectangleOnScreen(rectangle: android.graphics.Rect, immediate: Boolean): Boolean = false
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(10) }
            isFocusable = true
            isClickable = true
            clipChildren = false
            clipToPadding = false
            // 上下内边距必须足够大：焦点时 item 会放大 1.06 并上移 4dp，
            // 焦点框会被抬到 item 布局边界之外，而滚动容器会裁掉边界外的绘制，
            // 表现为焦点框顶边整条消失。18dp/16dp 可保证变换后的框完整留在边界内
            setPadding(dp(10), dp(18), dp(10), dp(16))
        }
        // 固定尺寸体系：图标盒、内衬板、描边框全部基于同一组常量，边界完全确定，
        // 不依赖 MATCH_PARENT 的自适应绘制，从机制上杜绝描边与图标错位/U 型断裂
        val iconBox = dp(iconSizeDp)          // 图标显示尺寸（固定）
        val framePad = dp(14)                 // 描边框与图标的间隔，足够大以区分描边与图标白边
        val plateSize = iconBox + framePad * 2 // 描边框尺寸（固定）
        val ring = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(Color.TRANSPARENT)
        }
        // 双层描边：底层深色轮廓 + 上层白色线，同心同圆角，形成深色包边
        val darkLine = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(0, Color.TRANSPARENT)
        }
        val whiteLine = GradientDrawable().apply {
            cornerRadius = dp(22).toFloat()
            setColor(Color.TRANSPARENT)
            setStroke(0, Color.TRANSPARENT)
        }
        val border = android.graphics.drawable.LayerDrawable(arrayOf(darkLine, whiteLine))
        val plate = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(plateSize, plateSize)
            background = ring
            foreground = border
            clipToOutline = false
            clipChildren = false
        }
        plate.addView(ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(iconBox, iconBox).apply {
                gravity = Gravity.CENTER
            }
            scaleType = ImageView.ScaleType.FIT_CENTER
            clipToOutline = false
            // 图标优先用后台线程预取的实例，避免在 UI 线程做跨进程调用
            val d = icon ?: try { packageManager.getApplicationIcon(app.packageName) } catch (e: Exception) { null }
            if (d != null) setImageDrawable(d)
            else setImageDrawable(roundedBg(Color.rgb(120, 130, 150), dp(36)))
        })
        val name = TextView(this).apply {
            text = app.label
            textSize = labelSizeSp
            setTextColor(Color.argb(225, 232, 236, 244))
            setPadding(dp(12), dp(7), dp(12), dp(4))
            gravity = Gravity.CENTER
            maxWidth = dp(176)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            background = roundedBg(Color.TRANSPARENT, dp(10))
            setShadowLayer(8f, 0f, 2f, Color.argb(150, 0, 0, 0))
        }
        name.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(9) }
        item.addView(plate)
        item.addView(name)
        applyFocusEffect(item, ring, border, plate, name, app.packageName)
        item.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (::settingsBtn.isInitialized && settingsBtn.visibility == View.VISIBLE) {
                            settingsBtn.requestFocus(); true
                        } else false
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (ConfigStore.allAppsEnabled) { showAllAppsDialog(); true } else false
                    }
                    else -> false
                }
            } else false
        }
        item.setOnClickListener { launchApp(app.packageName) }
        return item
    }

    /** 毛玻璃底：壁纸缩放到 1/24 再放大实现模糊，叠加半透明遮罩与细描边 */
    private fun glassBackground(radiusDp: Int = 30, scrimAlpha: Int = 196): android.graphics.drawable.LayerDrawable {
        val layers = ArrayList<android.graphics.drawable.Drawable>()
        try {
            val src = android.graphics.BitmapFactory.decodeResource(resources, R.drawable.wallpaper)
            if (src != null) {
                val sw = maxOf(1, src.width / 24)
                val sh = maxOf(1, src.height / 24)
                val small = android.graphics.Bitmap.createScaledBitmap(src, sw, sh, true)
                val big = android.graphics.Bitmap.createScaledBitmap(small, src.width, src.height, true)
                // 必须屏蔽固有尺寸，否则位图会把 WRAP_CONTENT 的卡片撑到全屏
                layers.add(object : android.graphics.drawable.BitmapDrawable(resources, big) {
                    override fun getIntrinsicWidth(): Int = -1
                    override fun getIntrinsicHeight(): Int = -1
                })
            }
        } catch (_: Exception) {
        }
        layers.add(GradientDrawable().apply { setColor(Color.argb(scrimAlpha, 16, 20, 27)) })
        layers.add(GradientDrawable().apply {
            setColor(Color.TRANSPARENT)
            cornerRadius = dp(radiusDp).toFloat()
            setStroke(dp(1), Color.argb(76, 255, 255, 255))
        })
        return android.graphics.drawable.LayerDrawable(layers.toTypedArray())
    }

    /** 全部应用面板：毛玻璃卡片 + 网格，遥控器选择，返回键关闭 */
    private fun showAllAppsDialog() {
        if (appsDialog?.isShowing == true) return
        val hidden = ConfigStore.hiddenApps
        // 优先用后台预取的缓存（零 IPC 打开面板）；缓存为空时同步枚举兜底
        val cached = allAppsCache
        val apps = if (cached.isNotEmpty()) {
            cached.values.map { it.info }.filter { it.packageName !in hidden }.sortedBy { it.label }
        } else {
            AppRepository.listApps(this).filter { it.packageName !in hidden }
        }
        if (apps.isEmpty()) {
            Toast.makeText(this, "没有可打开的应用", Toast.LENGTH_SHORT).show()
            return
        }
        val dlg = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        // 半透明遮罩，让弹层与桌面有层次
        val root = FrameLayout(this).apply { setBackgroundColor(Color.argb(172, 6, 8, 12)) }

        val cols = 6
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER
                leftMargin = dp(64)
                rightMargin = dp(64)
            }
            background = glassBackground(30, 224)
            clipToOutline = true
            setPadding(dp(42), dp(32), dp(42), dp(30))
            elevation = dp(14).toFloat()
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    o.setRoundRect(0, 0, v.width, v.height, dp(30).toFloat())
                }
            }
        }

        // 标题行
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(this).apply {
            text = "全部应用"
            textSize = 26f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
        })
        header.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
        header.addView(TextView(this).apply {
            text = apps.size.toString() + " 个应用 · 返回键关闭"
            textSize = 14f
            setTextColor(Color.argb(150, 200, 208, 220))
        })
        card.addView(header)
        card.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(18)
                bottomMargin = dp(12)
            }
            setBackgroundColor(Color.argb(36, 255, 255, 255))
        })

        val cells = apps.map { app ->
            buildGridCell(app) {
                launchApp(app.packageName)
                dlg.dismiss()
            }
        }
        val first = cells.firstOrNull()
        // 用真实单元格量出单行高度，避免网格测量在权重布局下失真
        val probe = cells.firstOrNull()
        val rowH = if (probe == null) dp(120) else {
            probe.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            maxOf(probe.measuredHeight, dp(96)) + dp(7)   // 含上下间距，避免末行被裁
        }
        val rows = (cells.size + cols - 1) / cols
        val maxScrollH = resources.displayMetrics.heightPixels - dp(112 + 124)
        val scrollH = minOf(rows * rowH, maxScrollH)

        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        var row: LinearLayout? = null
        cells.forEachIndexed { index, cell ->
            if (index % cols == 0) {
                row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                grid.addView(row)
            }
            row?.addView(cell)
        }
        // 最后一行不满 6 个时补占位，避免图标被拉宽
        val remainder = cells.size % cols
        if (remainder != 0) {
            repeat(cols - remainder) {
                row?.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                })
            }
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            clipToPadding = false
            addView(grid)
        }
        card.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, scrollH
        ))
        root.addView(card)
        dlg.setContentView(root)
        dlg.window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
        card.alpha = 0f
        card.scaleX = 0.97f
        card.scaleY = 0.97f
        val firstCell = first
        dlg.setOnShowListener {
            card.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(180)
                .setInterpolator(DecelerateInterpolator()).start()
            firstCell?.post { firstCell.requestFocus() }
        }
        dlg.setOnDismissListener {
            appsDialog = null
            restoreAppFocus()
        }
        dlg.show()
        appsDialog = dlg
    }

    private fun buildGridCell(app: AppInfo, onClick: () -> Unit): View {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(7)
                rightMargin = dp(7)
                topMargin = dp(3)
                bottomMargin = dp(3)
            }
            setPadding(dp(8), dp(10), dp(8), dp(10))
            isFocusable = true
            isClickable = true
            background = GradientDrawable().apply {
                setColor(Color.TRANSPARENT)
                cornerRadius = dp(16).toFloat()
                setStroke(dp(2), Color.TRANSPARENT)
            }
        }
        cell.addView(ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
            scaleType = ImageView.ScaleType.FIT_CENTER
            val d = allAppsCache[app.packageName]?.icon
                ?: try { packageManager.getApplicationIcon(app.packageName) } catch (e: Exception) { null }
            if (d != null) setImageDrawable(d)
            else setImageDrawable(roundedBg(Color.rgb(120, 130, 150), dp(18)))
        })
        val label = TextView(this).apply {
            text = app.label
            textSize = 14f
            setTextColor(Color.argb(215, 226, 232, 242))
            gravity = Gravity.CENTER
            maxWidth = dp(150)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(8), 0, 0)
        }
        cell.addView(label)
        cell.setOnFocusChangeListener { v, hasFocus ->
            v.animate().scaleX(if (hasFocus) 1.04f else 1f).scaleY(if (hasFocus) 1.04f else 1f)
                .setDuration(120).start()
            val bg = v.background as? GradientDrawable
            bg?.setColor(if (hasFocus) Color.argb(255, 38, 42, 52) else Color.TRANSPARENT)
            bg?.setStroke(dp(2), if (hasFocus) Color.argb(235, 255, 255, 255) else Color.TRANSPARENT)
            label.setTextColor(if (hasFocus) Color.WHITE else Color.argb(215, 226, 232, 242))
            label.setTypeface(null, if (hasFocus) Typeface.BOLD else Typeface.NORMAL)
        }
        cell.setOnClickListener { onClick() }
        return cell
    }

    private fun launchApp(pkg: String) {
        val launch = AppRepository.launchIntentFor(this, pkg)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(launch)
        } else {
            Toast.makeText(this, "该应用不可直接打开", Toast.LENGTH_SHORT).show()
        }
    }

    /** 从弹层返回或窗口重新获得焦点时，确保应用行有焦点 */
    private fun restoreAppFocus() {
        handler.postDelayed({
            val back = appViews[ConfigStore.lastFocusedPkg] ?: appItems.firstOrNull()
            if (back != null && !back.hasFocus()) back.requestFocus()
        }, 80)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && currentFocus == null) restoreAppFocus()
    }

    /** 应用不满一屏时整体居中，左右留白一致 */
    private fun centerAppsRow() {
        if (!::appsScroll.isInitialized || !::appsContainer.isInitialized) return
        val contentW = appsContainer.width
        val viewW = appsScroll.width
        // 末项自带 rightMargin 会让内容整体偏左，居中时补偿一半
        val last = appsContainer.getChildAt(appsContainer.childCount - 1)
        val trailing = ((last?.layoutParams as? LinearLayout.LayoutParams)?.rightMargin ?: 0)
        appsContainer.translationX = if (contentW in 1 until viewW) {
            (viewW - contentW) / 2f + trailing / 2f
        } else 0f
    }

    /** 让获得焦点的图标滚动到可视区域中间 */
    private fun scrollItemIntoView(v: View) {
        if (!::appsScroll.isInitialized || !::appsContainer.isInitialized) return
        // 仅当焦点图标超出可视区域时才滚动补足，不做居中滚动，
        // 避免每次切换焦点都让整行应用跟着平移
        val visLeft = v.left - appsScroll.scrollX
        val visRight = visLeft + v.width
        val maxScroll = maxOf(0, appsContainer.width - appsScroll.width)
        if (visLeft < 0) {
            appsScroll.smoothScrollTo(maxOf(0, v.left - dp(24)), 0)
        } else if (visRight > appsScroll.width) {
            appsScroll.smoothScrollTo((v.right + dp(24) - appsScroll.width).coerceIn(0, maxScroll), 0)
        }
    }

    private fun generatePairCodeIfNeeded() {
        if (ConfigStore.pairCode.isEmpty()) {
            val code = (100000..999999).random().toString()
            ConfigStore.pairCode = code
        }
        pairCodeText.text = "配对码: ${ConfigStore.pairCode}"
    }

    private fun showLocalIp() {
        val ip = getLocalIpAddress()
        ipText.text = "管理后台: http://$ip:8080"
    }

    private fun getLocalIpAddress(): String {
        try {
            val enums = java.net.NetworkInterface.getNetworkInterfaces()
            while (enums.hasMoreElements()) {
                val ni = enums.nextElement()
                val addresses = ni.inetAddresses
                while (addresses.hasMoreElements()) {
                    val addr = addresses.nextElement()
                    if (!addr.isLoopbackAddress && addr is java.net.InetAddress &&
                        addr.hostAddress.contains(".") && !addr.hostAddress.startsWith("169.254")) {
                        return addr.hostAddress
                    }
                }
            }
        } catch (_: Exception) {}
        return "设备IP"
    }
}
