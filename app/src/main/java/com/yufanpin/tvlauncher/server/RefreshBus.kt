package com.yufanpin.tvlauncher.server

object RefreshBus {
    @Volatile private var listener: (() -> Unit)? = null

    fun setListener(l: () -> Unit) { listener = l }
    fun clearListener() { listener = null }
    fun emit() { listener?.invoke() }
}
