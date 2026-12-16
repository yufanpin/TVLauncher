package com.yufanpin.tvlauncher.data

import android.content.Context
import android.content.SharedPreferences

object ConfigStore {
    private const val PREF = "launcher_config"
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
    }

    private fun ensure() {
        if (!::prefs.isInitialized) {
            throw IllegalStateException("ConfigStore not initialized")
        }
    }

    var hiddenApps: Set<String>
        get() {
            ensure()
            // 返回拷贝：SharedPreferences.getStringSet 返回的是内部实例，
            // 直接暴露出去，调用方一旦修改就会破坏 SP 缓存（且不会持久化）
            return prefs.getStringSet("hidden_apps", emptySet())?.toSet() ?: emptySet()
        }
        set(value) {
            ensure()
            prefs.edit().putStringSet("hidden_apps", value).apply()
        }

    var appOrder: List<String>
        get() {
            ensure()
            return prefs.getString("app_order", "")!!.split(",").filter { it.isNotEmpty() }
        }
        set(value) {
            ensure()
            prefs.edit().putString("app_order", value.joinToString(",")).apply()
        }

    /** 最近一次成功获取的天气快照（JSON），用于开机秒显 */
    var weatherCache: String
        get() { ensure(); return prefs.getString("weather_cache", "") ?: "" }
        set(value) { ensure(); prefs.edit().putString("weather_cache", value).apply() }

    var weatherCity: String
        get() { ensure(); return prefs.getString("weather_city", "Hangzhou") ?: "Hangzhou" }
        set(value) { ensure(); prefs.edit().putString("weather_city", value).apply() }

    var weatherLat: Double
        get() { ensure(); return prefs.getFloat("weather_lat", 30.27f).toDouble() }
        set(value) { ensure(); prefs.edit().putFloat("weather_lat", value.toFloat()).apply() }

    var weatherLon: Double
        get() { ensure(); return prefs.getFloat("weather_lon", 120.15f).toDouble() }
        set(value) { ensure(); prefs.edit().putFloat("weather_lon", value.toFloat()).apply() }

    var pairCode: String
        get() { ensure(); return prefs.getString("pair_code", "") ?: "" }
        set(value) { ensure(); prefs.edit().putString("pair_code", value).apply() }

    var adminToken: String
        get() { ensure(); return prefs.getString("admin_token", "") ?: "" }
        set(value) { ensure(); prefs.edit().putString("admin_token", value).apply() }

    var wallpaperMode: String
        get() { ensure(); return prefs.getString("wallpaper_mode", "default") ?: "default" }
        set(value) { ensure(); prefs.edit().putString("wallpaper_mode", value).apply() }

    /** 上次在桌面获得焦点的应用包名，用于刷新后恢复遥控器选中位置 */
    var lastFocusedPkg: String
        get() { ensure(); return prefs.getString("last_focused_pkg", "") ?: "" }
        set(value) { ensure(); prefs.edit().putString("last_focused_pkg", value).apply() }

    /** 是否在桌面常显后台地址与配对码（关闭时按遥控器菜单键可临时呼出） */
    var showAdminInfo: Boolean
        get() { ensure(); return prefs.getBoolean("show_admin_info", false) }
        set(value) { ensure(); prefs.edit().putBoolean("show_admin_info", value).apply() }

    /** 是否在桌面右上角显示「设置」按钮 */
    var showSettingsButton: Boolean
        get() { ensure(); return prefs.getBoolean("show_settings_button", true) }
        set(value) { ensure(); prefs.edit().putBoolean("show_settings_button", value).apply() }

    /** 桌面显示的 5 个应用（顺序即桌面顺序） */
    var favorites: List<String>
        get() {
            ensure()
            return prefs.getString("favorites", "")!!.split(",").filter { it.isNotEmpty() }.take(5)
        }
        set(value) {
            ensure()
            prefs.edit().putString("favorites", value.take(5).joinToString(",")).apply()
        }

    /** 是否允许在桌面用遥控器下键呼出「全部应用」面板 */
    var allAppsEnabled: Boolean
        get() { ensure(); return prefs.getBoolean("all_apps_enabled", false) }
        set(value) { ensure(); prefs.edit().putBoolean("all_apps_enabled", value).apply() }

    var autoSetHome: Boolean
        get() { ensure(); return prefs.getBoolean("auto_set_home", true) }
        set(value) { ensure(); prefs.edit().putBoolean("auto_set_home", value).apply() }

    /** 【已废弃，仅为兼容旧配置保留，代码不再读写】旧版曾用它标记是否已覆盖系统壁纸 */
    var systemWallpaperSynced: Boolean
        get() { ensure(); return prefs.getBoolean("system_wallpaper_synced", false) }
        set(value) { ensure(); prefs.edit().putBoolean("system_wallpaper_synced", value).apply() }

    // ── 后台在线应用限制 ──

    /** 是否启用后台应用数量限制（默认关闭：杀进程有副作用，需用户明确开启） */
    var runningLimitEnabled: Boolean
        get() { ensure(); return prefs.getBoolean("running_limit_enabled", false) }
        set(value) { ensure(); prefs.edit().putBoolean("running_limit_enabled", value).apply() }

    /** 后台在线应用上限（1~30） */
    var maxRunningApps: Int
        get() { ensure(); return prefs.getInt("max_running_apps", 8).coerceIn(1, 30) }
        set(value) { ensure(); prefs.edit().putInt("max_running_apps", value.coerceIn(1, 30)).apply() }

    /** 白名单：永不淘汰的应用包名 */
    var protectedApps: Set<String>
        get() {
            ensure()
            return prefs.getStringSet("protected_apps", emptySet())?.toSet() ?: emptySet()
        }
        set(value) { ensure(); prefs.edit().putStringSet("protected_apps", value).apply() }

    fun addHidden(pkg: String) {
        hiddenApps = hiddenApps + pkg
    }

    fun removeHidden(pkg: String) {
        hiddenApps = hiddenApps - pkg
    }

    fun moveApp(pkg: String, direction: Int) {
        val list = appOrder.toMutableList()
        val idx = list.indexOf(pkg)
        if (idx < 0) return
        val target = idx + direction
        if (target in 0 until list.size) {
            java.util.Collections.swap(list, idx, target)
            appOrder = list
        }
    }
}
