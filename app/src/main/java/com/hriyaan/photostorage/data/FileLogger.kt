package com.hriyaan.photostorage.data

import android.content.Context
import java.io.File
import java.io.FileWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FileLogger private constructor(context: Context) {

    private val prefs = PrefsStore(context.applicationContext)
    private val logDir = File(context.applicationContext.filesDir, "logs").apply { mkdirs() }
    private val logFile = File(logDir, "app.log")
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    fun d(tag: String, message: String) = maybeWrite("D", tag, message)
    fun i(tag: String, message: String) = maybeWrite("I", tag, message)
    fun w(tag: String, message: String) = maybeWrite("W", tag, message)
    fun e(tag: String, message: String) = maybeWrite("E", tag, message)
    fun e(tag: String, message: String, throwable: Throwable) = maybeWrite("E", tag, "$message\n${throwable.stackTraceToString()}")

    fun start() {
        prefs.setDiagnosticsEnabled(true)
        prefs.setDiagnosticsStartedAt(System.currentTimeMillis())
        i("FileLogger", "Diagnostics started")
    }

    fun stop() {
        i("FileLogger", "Diagnostics stopped")
        prefs.setDiagnosticsEnabled(false)
        prefs.setDiagnosticsStartedAt(null)
    }

    fun isRunning(): Boolean = prefs.isDiagnosticsEnabled()

    fun getLogFile(): File = logFile

    fun getLogSizeBytes(): Long = logFile.length()

    fun clear() {
        synchronized(lock) {
            logFile.delete()
        }
    }

    private fun maybeWrite(level: String, tag: String, message: String) {
        if (level == LEVEL_DEBUG && !prefs.isDiagnosticsEnabled()) return
        synchronized(lock) {
            trimIfNeeded()
            FileWriter(logFile, true).use { writer ->
                val timestamp = dateFormat.format(Date())
                writer.appendLine("$timestamp [$level] $tag: $message")
            }
        }
    }

    private fun trimIfNeeded() {
        val length = logFile.length()
        if (length <= MAX_LOG_SIZE_BYTES) return
        val bytes = logFile.readBytes()
        val targetStart = (length - RECENT_LOG_SIZE_BYTES).toInt().coerceAtLeast(0)
        val tail = bytes.copyOfRange(targetStart, bytes.size)
        val newlineIndex = tail.indexOf('\n'.toByte())
        val keepFrom = if (newlineIndex == -1) targetStart else targetStart + newlineIndex + 1
        logFile.writeBytes(bytes.copyOfRange(keepFrom, bytes.size))
    }

    companion object {
        private const val LEVEL_DEBUG = "D"
        private const val MAX_LOG_SIZE_BYTES = 1024L * 1024L
        private const val RECENT_LOG_SIZE_BYTES = 512L * 1024L
        private val lock = Any()

        @Volatile
        private var instance: FileLogger? = null

        fun getInstance(context: Context): FileLogger {
            return instance ?: synchronized(lock) {
                instance ?: FileLogger(context.applicationContext).also { instance = it }
            }
        }
    }
}
