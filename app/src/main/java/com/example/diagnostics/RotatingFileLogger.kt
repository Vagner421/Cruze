package com.example.diagnostics

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

enum class LogSeverity { INFO, WARN, ERROR }

data class DiagnosticLogEntry(
    val timestampMs: Long,
    val severity: LogSeverity,
    val tag: String,
    val message: String
)

interface DiagnosticLogger {
    val entries: StateFlow<List<DiagnosticLogEntry>>
    fun info(tag: String, message: String)
    fun warn(tag: String, message: String)
    fun error(tag: String, message: String, throwable: Throwable? = null)
    fun exportLogsText(): String
    fun clear()
}

class RotatingFileLogger(
    context: Context,
    private val maxBytesPerFile: Long = 128 * 1024L,
    private val maxMemoryEntries: Int = 150
) : DiagnosticLogger {

    private val memoryLock = Any()
    private val queueLock = Any()
    private val fileLock = Any()
    private val logDir = File(context.filesDir, "logs").apply { mkdirs() }
    private val currentLogFile = File(logDir, "cruze_diag_0.log")
    private val archiveLogFile = File(logDir, "cruze_diag_1.log")
    private val ringBuffer = ArrayDeque<DiagnosticLogEntry>(maxMemoryEntries)
    private val pendingQueue = ArrayDeque<DiagnosticLogEntry>(64)
    private var pendingClear = false

    private val dateFormatterLocal = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    private val wakeSignal = Channel<Unit>(capacity = Channel.CONFLATED)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

    private val _entries = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    override val entries: StateFlow<List<DiagnosticLogEntry>> = _entries.asStateFlow()

    init {
        writerScope.launch {
            for (ignored in wakeSignal) {
                synchronized(fileLock) {
                    drainQueueLocked()
                }
            }
        }
    }

    override fun info(tag: String, message: String) = append(LogSeverity.INFO, tag, message)

    override fun warn(tag: String, message: String) = append(LogSeverity.WARN, tag, message)

    override fun error(tag: String, message: String, throwable: Throwable?) {
        val fullMessage = if (throwable != null) {
            "$message (${throwable.javaClass.simpleName}: ${throwable.message ?: "unknown"})"
        } else {
            message
        }
        append(LogSeverity.ERROR, tag, fullMessage)
    }

    private fun append(severity: LogSeverity, tag: String, message: String) {
        val entry = DiagnosticLogEntry(
            timestampMs = System.currentTimeMillis(),
            severity = severity,
            tag = tag,
            message = message
        )
        synchronized(memoryLock) {
            if (ringBuffer.size >= maxMemoryEntries) {
                ringBuffer.removeFirst()
            }
            ringBuffer.addLast(entry)
            _entries.value = ArrayList(ringBuffer)
        }
        synchronized(queueLock) {
            if (pendingQueue.size >= 512) {
                pendingQueue.removeFirst()
            }
            pendingQueue.addLast(entry)
        }
        wakeSignal.trySend(Unit)
    }

    private fun drainQueueLocked() {
        val shouldClear: Boolean
        val batch: List<DiagnosticLogEntry>
        synchronized(queueLock) {
            shouldClear = pendingClear
            pendingClear = false
            batch = if (pendingQueue.isEmpty()) {
                emptyList()
            } else {
                ArrayList(pendingQueue).also { pendingQueue.clear() }
            }
        }
        if (shouldClear) {
            runCatching {
                currentLogFile.delete()
                archiveLogFile.delete()
            }
        }
        if (batch.isNotEmpty()) {
            flushBatchLocked(batch)
        }
    }

    private fun flushBatchLocked(batch: List<DiagnosticLogEntry>) {
        val formatter = dateFormatterLocal.get()!!
        val sb = StringBuilder(batch.size * 96)
        for (entry in batch) {
            sb.append(formatter.format(Date(entry.timestampMs)))
                .append(" [").append(entry.severity.name).append("] [")
                .append(entry.tag).append("] ")
                .append(entry.message).append('\n')
        }
        runCatching {
            rotateIfNeeded()
            currentLogFile.appendText(sb.toString())
        }
    }

    private fun rotateIfNeeded() {
        if (currentLogFile.exists() && currentLogFile.length() >= maxBytesPerFile) {
            if (archiveLogFile.exists()) {
                archiveLogFile.delete()
            }
            currentLogFile.renameTo(archiveLogFile)
        }
    }

    override fun exportLogsText(): String = synchronized(fileLock) {
        drainQueueLocked()
        val sb = StringBuilder()
        runCatching {
            if (archiveLogFile.exists()) {
                sb.append(archiveLogFile.readText())
            }
            if (currentLogFile.exists()) {
                sb.append(currentLogFile.readText())
            }
        }
        if (sb.isEmpty()) {
            val formatter = dateFormatterLocal.get()!!
            val snapshot = synchronized(memoryLock) { ArrayList(ringBuffer) }
            snapshot.forEach {
                sb.append("${formatter.format(Date(it.timestampMs))} [${it.severity.name}] [${it.tag}] ${it.message}\n")
            }
        }
        sb.toString().ifBlank { "Nenhum evento de diagnóstico registrado." }
    }

    override fun clear() {
        synchronized(memoryLock) {
            ringBuffer.clear()
            _entries.value = emptyList()
        }
        synchronized(queueLock) {
            pendingQueue.clear()
            pendingClear = true
        }
        wakeSignal.trySend(Unit)
    }
}
