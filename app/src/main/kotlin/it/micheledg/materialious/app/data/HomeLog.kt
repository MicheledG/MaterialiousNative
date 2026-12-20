package it.micheledg.materialious.app.data

/**
 * Where the Home feed explains itself: one line per source (candidates in, kept, dropped and why) under the logcat
 * tag `HomeFeed`. Titles and ids are never written, only counts. [sink] is replaceable so a test can read the lines.
 */
object HomeLog {
    const val TAG = "HomeFeed"

    @Volatile
    var sink: (String) -> Unit = { line -> runCatching { android.util.Log.i(TAG, line) } }

    fun d(line: String) = sink(line)
}
