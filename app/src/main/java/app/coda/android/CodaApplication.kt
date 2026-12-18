package app.coda.android

import android.app.Application
import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Crash log persisted in filesDir/crash.log, surfaced on the Sources page
 *  so the user can screenshot/copy it after a mid-song crash. */
object CrashLog {
    private fun file(context: Context) = File(context.filesDir, "crash.log")

    fun record(context: Context, threadName: String, error: Throwable, fatal: Boolean) {
        runCatching {
            val sw = StringWriter()
            error.printStackTrace(PrintWriter(sw))
            val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date())
            val entry = "=== $time ${if (fatal) "FATAL" else "nonfatal"} [$threadName] " +
                "${error.javaClass.name}: ${error.message}\n$sw\n"
            val f = file(context)
            val old = if (f.exists()) f.readText() else ""
            f.writeText((old + entry).takeLast(24_000))
        }
    }

    fun summary(context: Context): String? = runCatching {
        val f = file(context)
        if (!f.exists() || f.length() == 0L) return null
        val text = f.readText()
        val last = text.substringAfterLast("===", text)
        val lines = last.lines().filter { it.isNotBlank() }
        val head = lines.firstOrNull()?.trim().orEmpty()
        val frames = lines.drop(1)
            .filter { it.trimStart().startsWith("at app.coda") }
            .take(4).joinToString("\n") { it.trim() }
        if (head.isEmpty()) null else head + if (frames.isNotEmpty()) "\n$frames" else ""
    }.getOrNull()

    fun full(context: Context): String = runCatching {
        val f = file(context)
        if (f.exists()) f.readText().takeLast(12_000) else ""
    }.getOrDefault("")

    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }
}

class CodaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            CrashLog.record(this, thread.name, error, fatal = true)
            previous?.uncaughtException(thread, error)
        }
    }
}
