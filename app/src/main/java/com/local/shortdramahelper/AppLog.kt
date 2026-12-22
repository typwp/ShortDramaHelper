package com.local.shortdramahelper

import android.os.Handler
import android.os.Looper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet

object AppLog {
    private const val MAX_LINES = 40
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.CHINA)
    private val lines = ArrayDeque<String>()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Synchronized
    fun add(message: String) {
        val stamp = timeFormat.format(Date())
        lines.addLast("[$stamp] $message")
        while (lines.size > MAX_LINES) {
            lines.removeFirst()
        }
        mainHandler.post {
            listeners.forEach { it.invoke() }
        }
    }

    @Synchronized
    fun clear() {
        lines.clear()
        mainHandler.post {
            listeners.forEach { it.invoke() }
        }
    }

    @Synchronized
    fun dump(): String {
        return if (lines.isEmpty()) "暂无日志" else lines.joinToString("\n")
    }

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }
}
