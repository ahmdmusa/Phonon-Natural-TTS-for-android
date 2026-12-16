package ai.gradium.phonon.tts

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A plain text record of what the engine was doing when something went wrong.
 *
 * On a phone there is no terminal and no logcat, so when the app dies the reason dies with it.
 * Every stage of a synthesis request is written here, a crash is written with its stack trace,
 * and the file can be shared from the settings screen. It is capped so it cannot grow without
 * limit on someone's storage.
 */
object CrashLog {
    private const val TAG = "PhononCrashLog"
    private const val FILE = "phonon-log.txt"
    private const val MAX_BYTES = 64 * 1024

    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun write(context: Context, line: String) {
        try {
            val file = File(context.filesDir, FILE)
            if (file.length() > MAX_BYTES) {
                val kept = file.readLines().takeLast(400)
                file.writeText(kept.joinToString("\n") + "\n")
            }
            file.appendText("${stamp.format(Date())} $line\n")
        } catch (t: Throwable) {
            Log.w(TAG, "could not write the log", t)
        }
    }

    fun file(context: Context): File = File(context.filesDir, FILE)

    @Synchronized
    fun clear(context: Context) {
        runCatching { file(context).delete() }
    }

    /** Records the crash that is about to kill the process, then lets it continue. */
    fun install(context: Context) {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            write(context, "CRASH in ${thread.name}: ${error.javaClass.name}: ${error.message}")
            write(context, error.stackTraceToString().take(4000))
            previous?.uncaughtException(thread, error)
        }
    }
}
