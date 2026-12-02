package de.komet.chat.util

import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A tiny on-device log. There is no crash reporting in this app on purpose: everything
 * stays on the phone and the user decides when to share a log.
 *
 * Each entry carries a monotonically increasing [Entry.seq]. Two lines can have the same
 * text and the same timestamp, so the sequence number is the only safe list key.
 */
object Diag {

    data class Entry(val seq: Long, val text: String)

    private const val MAX_LINES = 400
    private val lines = ArrayDeque<Entry>()
    private val time = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)
    private var seq = 0L
    private var lastError: String? = null

    private val _entries = MutableStateFlow<List<Entry>>(emptyList())
    val entries: StateFlow<List<Entry>> = _entries.asStateFlow()

    @Synchronized
    fun log(tag: String, message: String) {
        val entry = Entry(++seq, "${time.format(Date())} [$tag] $message")
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast(entry)
        _entries.value = lines.toList()
    }

    @Synchronized
    fun error(tag: String, message: String, throwable: Throwable? = null) {
        val detail = buildString {
            append(message)
            if (throwable != null) {
                append(" · ").append(throwable.javaClass.simpleName).append(": ").append(throwable.message)
            }
        }
        lastError = detail
        log("$tag!", detail)
    }

    @Synchronized
    fun snapshot(): List<Entry> = lines.toList()

    @Synchronized
    fun plainText(): String = lines.joinToString("\n") { it.text }

    @Synchronized
    fun lastError(): String? = lastError

    fun installCrashHandler(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val dir = File(context.filesDir, "logs").apply { mkdirs() }
                File(dir, "crash-${System.currentTimeMillis()}.txt").writeText(
                    buildString {
                        append(deviceReport(context))
                        append("\n\n--- log ---\n")
                        append(plainText())
                        append("\n\n--- stack ---\n")
                        append(throwable.stackTraceToString())
                    },
                )
                Diag.error("Crash", "${thread.name} ist abgestürzt", throwable)
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun deviceReport(context: Context): String = buildString {
        appendLine("Komet ${versionName(context)}")
        appendLine("Gerät: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val info = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        appendLine("RAM frei: ${info.availMem / (1024 * 1024)} MB / insgesamt ${info.totalMem / (1024 * 1024)} MB")
        appendLine("Low-RAM-Gerät: ${am.isLowRamDevice}")
        appendLine("Thermalstatus: ${thermalLabel(context)}")
    }

    /**
     * How hard the SoC is being throttled. Long chats on "Stark" heat the phone up and
     * Android silently halves the decode rate; showing this explains the slowdown.
     */
    fun thermalLabel(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "unbekannt (Android < 10)"
        val power = context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        return when (power.currentThermalStatus) {
            android.os.PowerManager.THERMAL_STATUS_NONE -> "normal"
            android.os.PowerManager.THERMAL_STATUS_LIGHT -> "leicht"
            android.os.PowerManager.THERMAL_STATUS_MODERATE -> "mäßig (drosselt)"
            android.os.PowerManager.THERMAL_STATUS_SEVERE -> "stark (deutlich langsamer)"
            android.os.PowerManager.THERMAL_STATUS_CRITICAL -> "kritisch"
            android.os.PowerManager.THERMAL_STATUS_EMERGENCY -> "Notfall"
            android.os.PowerManager.THERMAL_STATUS_SHUTDOWN -> "Abschaltung"
            else -> "unbekannt"
        }
    }

    fun export(context: Context): File {
        val dir = File(context.cacheDir, "logs").apply { mkdirs() }
        val file = File(dir, "komet-log.txt")
        file.writeText(
            buildString {
                appendLine(deviceReport(context))
                appendLine()
                appendLine("--- log ---")
                append(plainText())
            },
        )
        return file
    }

    fun shareIntent(context: Context, file: File): Intent {
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Komet-Log")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun versionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")
}
