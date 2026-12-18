package app.coda.android

import android.app.Application
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Records the last crash to filesDir/crash.log for diagnosis, then delegates. */
class CodaApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                File(filesDir, "crash.log").writeText(
                    "${System.currentTimeMillis()} ${thread.name}\n$sw"
                )
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
