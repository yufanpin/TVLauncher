package com.yufanpin.tvlauncher.server

object RefreshBus {
    @Volatile private var listener: (() -> Unit)? = null
    @Volatile private var weatherListener: (() -> Unit)? = null

    fun setListener(l: () -> Unit) { listener = l }
    fun clearListener() { listener = null }
    fun emit() { listener?.invoke() }

    fun setWeatherListener(l: () -> Unit) { weatherListener = l }
    fun clearWeatherListener() { weatherListener = null }
    fun emitWeather() { weatherListener?.invoke() }
}
