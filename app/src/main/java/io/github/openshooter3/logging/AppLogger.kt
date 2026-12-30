package io.github.openshooter3.logging

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import java.io.BufferedWriter
import java.io.File
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Optional on-device diagnostic log. When enabled from the Settings toggle,
 * lines are appended (and flushed immediately) to a timestamped .log file in
 * the public Downloads/OpenShooter3 folder (API 29+); on older Android the
 * app-specific external files dir is used because writing to public
 * Downloads requires storage permission there.
 */
object AppLogger {
    private const val PREFS = "openshooter3_prefs"
    private const val KEY_ENABLED = "logging_enabled"
    private val HEADER =
        "===== OpenShooter3 log | Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) | ${Build.MANUFACTURER} ${Build.MODEL} ====="

    private val lock = Any()
    private var appContext: Context? = null
    private var writer: BufferedWriter? = null

    @Volatile
    var isEnabled: Boolean = false
        private set

    @Volatile
    var fileLabel: String = ""
        private set

    private val lineTime = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US) }
    private val fileTime = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)

    fun init(context: Context) {
        appContext = context.applicationContext
        val enabled = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_ENABLED, false)
        if (enabled) {
            synchronized(lock) {
                isEnabled = true
                startLocked()
            }
        }
    }

    fun setEnabled(context: Context, enabled: Boolean) {
        appContext = context.applicationContext
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_ENABLED, enabled).apply()
        synchronized(lock) {
            if (enabled && !isEnabled) {
                isEnabled = true
                startLocked()
            } else if (!enabled && isEnabled) {
                isEnabled = false
                stopLocked()
            }
        }
        if (enabled) log("AppLogger", "Logging enabled")
    }

    fun log(tag: String, message: String) {
        if (!isEnabled) return
        val ts = lineTime.get().format(Date())
        synchronized(lock) {
            runCatching {
                writer?.write("$ts [$tag] $message\n")
                writer?.flush()
            }
        }
    }

    private fun startLocked() {
        val ctx = appContext ?: return
        val name = "openshooter3-${fileTime.format(Date())}.log"
        var w: BufferedWriter? = null
        var label = ""
        var usedMediaStore = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                    put(MediaStore.Downloads.RELATIVE_PATH, "Download/OpenShooter3")
                }
                val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    val stream = ctx.contentResolver.openOutputStream(uri, "wa")
                    if (stream != null) {
                        w = BufferedWriter(OutputStreamWriter(stream, Charsets.UTF_8))
                        label = "Downloads/OpenShooter3/$name"
                        usedMediaStore = true
                    }
                }
            }
        }
        if (w == null) {
            // Pre-API 29 (or MediaStore failure): app-specific external dir.
            val dir = ctx.getExternalFilesDir("OpenShooter3") ?: File(ctx.filesDir, "OpenShooter3")
            dir.mkdirs()
            val file = File(dir, name)
            w = java.io.FileOutputStream(file, true).bufferedWriter(Charsets.UTF_8)
            label = file.absolutePath
        }
        writer = w
        fileLabel = label
        val ts = lineTime.get().format(Date())
        runCatching {
            w.write("$ts [AppLogger] $HEADER\n")
            w.write("$ts [AppLogger] Log file: $label (MediaStore=$usedMediaStore)\n")
            w.flush()
        }
    }

    private fun stopLocked() {
        runCatching { writer?.close() }
        writer = null
        fileLabel = ""
    }
}
