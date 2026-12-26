package com.trailnav.offline

import android.app.Application
import com.trailnav.offline.data.repository.TrailRepository
import org.maplibre.android.MapLibre
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

class TrailNavApp : Application() {

    lateinit var repository: TrailRepository
        private set

    override fun onCreate() {
        super.onCreate()
        installCrashLogger()
        MapLibre.getInstance(this)
        repository = TrailRepository(this)
    }

    override fun onTerminate() {
        super.onTerminate()
        repository.mbTilesServer.shutdown()
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val sw = StringWriter()
                throwable.printStackTrace(PrintWriter(sw))
                val file = File(getExternalFilesDir(null) ?: filesDir, CRASH_LOG_FILE)
                file.writeText("Thread: ${thread.name}\n$sw")
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun consumeLastCrashLog(): String? {
        val file = File(getExternalFilesDir(null) ?: filesDir, CRASH_LOG_FILE)
        if (!file.exists()) return null
        val text = runCatching { file.readText() }.getOrNull()
        runCatching { file.delete() }
        return text
    }

    companion object {
        private const val CRASH_LOG_FILE = "last_crash.txt"
    }
}
