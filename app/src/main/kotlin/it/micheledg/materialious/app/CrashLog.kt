package it.micheledg.materialious.app

import android.content.Context
import java.io.File

/**
 * Keeps the stack trace of the last uncaught exception in app storage so the owner can send it from
 * Settings, About, "Copy diagnostics". Only the exception class names, the frames and the thread name are
 * written; the exception messages are left out because they can carry a server address or a user name.
 */
object CrashLog {
    private const val FILE = "last-crash.txt"
    private const val MAX_CHARS = 6_000

    fun install(context: Context) {
        val dir = context.applicationContext.filesDir
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { File(dir, FILE).writeText(render(thread.name, error, System.currentTimeMillis())) }
            previous?.uncaughtException(thread, error)
        }
    }

    fun last(context: Context): String? =
        runCatching { File(context.applicationContext.filesDir, FILE).takeIf { it.isFile }?.readText() }.getOrNull()

    fun render(thread: String, error: Throwable, nowMillis: Long): String = buildString {
        appendLine("${java.time.Instant.ofEpochMilli(nowMillis)} thread $thread")
        var cause: Throwable? = error
        var depth = 0
        while (cause != null && depth < 6) {
            appendLine(if (depth == 0) cause.javaClass.name else "Caused by ${cause.javaClass.name}")
            cause.stackTrace.take(25).forEach { appendLine("  at $it") }
            cause = cause.cause?.takeIf { it !== cause }
            depth++
        }
    }.take(MAX_CHARS)
}
