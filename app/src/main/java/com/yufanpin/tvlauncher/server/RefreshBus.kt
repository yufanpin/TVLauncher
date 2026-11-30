package com.yufanpin.tvlauncher.server

object RefreshBus {
    @Volatile private var listener: (() -> Unit)? = null
    @Volatile private var weatherListener: (() -> Unit)? = null

    fun setListener(l: () -> Unit) { listener = l }
    fun clearListener() { listener = null }
    fun emit() { listener?.invoke() }

    fun setWeatherListener(l: () -> Unit) { weatherListener = l }
    fun clearWeatherListener() { weatherListener = null }
    fun emitWeather() {
        // 异步发射，避免阻塞调用方的 HTTP 线程
        Thread {
            try { weatherListener?.invoke() } catch (_: Exception) {}
        }.apply { isDaemon = true }.start()
    }
}
