package com.yufanpin.tvlauncher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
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
    private lateinit var weatherTemp: TextView
    private lateinit var weatherDesc: TextView
    private lateinit var weatherCity: TextView
    private lateinit var timeText: TextView
    private lateinit var pairCodeText: TextView
    private lateinit var ipText: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val clockRunnable = object : Runnable {
        override fun run() {
            val now = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
            timeText.text = now
            handler.postDelayed(this, 30_000)
        }
    }
    private val weatherRunnable = object : Runnable {
        override fun run() {
            loadWeather()
            handler.postDelayed(this, 180_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ConfigStore.init(applicationContext)
        setContentView(buildUI())
        requestPermissionsIfNeeded()
        LocalServerService.start(this)
        clockRunnable.run()
        loadApps()
        generatePairCodeIfNeeded()
        showLocalIp()
        RefreshBus.setListener { handler.post { loadApps() } }
        RefreshBus.setWeatherListener { handler.post { loadWeather() } }
        weatherRunnable.run()
    }

    override fun onDestroy() {
        handler.removeCallbacks(clockRunnable)
        handler.removeCallbacks(weatherRunnable)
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
        val root = FrameLayout(this).apply { setBackgroundColor(Color.rgb(12, 13, 17)) }

        // 壁纸
        val wallpaper = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            setImageResource(R.drawable.wallpaper)
            alpha = 0.92f
        }
        root.addView(wallpaper)

        // 底部渐变遮罩
        val shade = View(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, dp(560)
            ).apply { gravity = Gravity.BOTTOM }
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.TRANSPARENT, Color.argb(220, 6, 7, 10))
            )
        }
        root.addView(shade)

        // 内容层
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(dp(72), dp(56), dp(72), dp(96))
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
        val settingsBtn = TextView(this).apply {
            text = "  设置  "
            textSize = 20f
            setTextColor(Color.rgb(60, 60, 70))
            background = roundedBg(Color.WHITE, dp(24))
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener {
                val i = Intent(Settings.ACTION_SETTINGS)
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
            }
        }
        topBar.addView(brand)
        topBar.addView(spacer)
        topBar.addView(timeText)
        topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(24), 1) })
        topBar.addView(settingsBtn)
        content.addView(topBar)

        // 天气卡片
        val weatherCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(560), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(32)
            }
            background = roundedBg(Color.argb(70, 90, 100, 110), dp(28))
            setPadding(dp(32), dp(24), dp(32), dp(24))
        }
        val weatherRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        weatherTemp = TextView(this).apply {
            text = "--°C"
            textSize = 68f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.NORMAL)
        }
        weatherTemp.layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )
        weatherDesc = TextView(this).apply {
            text = "获取中…"
            textSize = 26f
            setTextColor(Color.rgb(240, 240, 245))
            setPadding(dp(20), 0, 0, 0)
        }
        weatherRow.addView(weatherTemp)
        weatherRow.addView(weatherDesc)
        weatherCity = TextView(this).apply {
            text = ""
            textSize = 20f
            setTextColor(Color.argb(210, 230, 230, 235))
        }
        weatherCard.addView(weatherRow)
        weatherCard.addView(weatherCity)
        content.addView(weatherCard)

        // 弹性空间
        content.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        })

        // 常用应用标题
        val section = TextView(this).apply {
            text = "常用应用"
            textSize = 30f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(16))
        }
        content.addView(section)

        // 应用横向列表
        appsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val scroll = HorizontalScrollViewCompat(this).apply {
            addView(appsContainer)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        content.addView(scroll)

        // 底部提示行
        val infoRow = LinearLayout(this).apply {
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

    private inner class HorizontalScrollViewCompat(ctx: android.content.Context) : android.widget.HorizontalScrollView(ctx)

    private fun roundedBg(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = radius.toFloat() }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun loadWeather() {
        weatherTemp.text = "--°C"
        weatherDesc.text = "获取中…"
        lifecycleScope.launch {
            val w = WeatherRepository.fetch()
            weatherTemp.text = w.temperature
            weatherDesc.text = w.description
            weatherCity.text = w.city
        }
    }

    private fun loadApps() {
        appsContainer.removeAllViews()
        val hidden = ConfigStore.hiddenApps
        val apps = AppRepository.listApps(this).filter { it.packageName !in hidden }
        if (apps.isEmpty()) {
            appsContainer.addView(TextView(this).apply {
                text = "暂无应用"
                setTextColor(Color.WHITE)
                textSize = 24f
            })
            return
        }
        var focused = false
        for (app in apps) {
            val item = buildAppItem(app)
            appsContainer.addView(item)
            if (!focused && AppRepository.isLaunchable(this, app.packageName)) {
                item.post { item.requestFocus() }
                focused = true
            }
        }
    }

    private fun buildAppItem(app: AppInfo): View {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(28) }
            isFocusable = true
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        // 图标容器：真实 App 图标 + 焦点白色描边
        val iconFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(150), dp(150))
            background = GradientDrawable().apply {
                cornerRadius = dp(40).toFloat()
                setStroke(0, Color.TRANSPARENT)
            }
        }
        val icon = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            val d = try { packageManager.getApplicationIcon(app.packageName) } catch (e: Exception) { null }
            if (d != null) setImageDrawable(d)
            else {
                setImageDrawable(roundedBg(Color.rgb(120, 130, 150), dp(40)))
            }
        }
        iconFrame.addView(icon)
        val name = TextView(this).apply {
            text = app.label
            textSize = 22f
            setTextColor(Color.rgb(225, 228, 235))
            setPadding(0, dp(12), 0, 0)
            gravity = Gravity.CENTER
            maxWidth = dp(200)
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        item.addView(iconFrame)
        item.addView(name)
        item.setOnFocusChangeListener { v, hasFocus ->
            val scale = if (hasFocus) 1.14f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(140).start()
            (iconFrame.background as? GradientDrawable)?.setStroke(
                if (hasFocus) dp(5) else 0,
                if (hasFocus) Color.WHITE else Color.TRANSPARENT
            )
            name.setTextColor(if (hasFocus) Color.WHITE else Color.rgb(225, 228, 235))
        }
        item.setOnClickListener {
            val launch = packageManager.getLaunchIntentForPackage(app.packageName)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launch)
            } else {
                Toast.makeText(this, "该应用不可直接打开", Toast.LENGTH_SHORT).show()
            }
        }
        return item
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
