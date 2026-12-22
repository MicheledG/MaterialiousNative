package it.micheledg.materialious.app.data

/** How often a card was shown, and the last day (since the epoch) it was. */
data class Shown(val count: Int, val day: Long)

/**
 * How often a card was shown on this device without its video being watched: the engine lets a video nobody opens
 * sink. Kept on the device, not synced: it is about what this screen has already offered. Port of the web's `seen.ts`.
 */
object SeenCards {
    const val MAX = 600
    /** After this many days an old showing no longer counts against a video. */
    const val DAYS = 14
    private const val DAY_MS = 86_400_000L

    /** One more showing for each id; the oldest entries make room. */
    fun add(seen: Map<String, Shown>, videoIds: List<String>, now: Long): Map<String, Shown> {
        val day = now / DAY_MS
        val out = LinkedHashMap<String, Shown>()
        for ((id, entry) in seen) if (day - entry.day <= DAYS) out[id] = entry
        for (id in videoIds) out[id] = Shown((out[id]?.count ?: 0) + 1, day)
        if (out.size > MAX) out.entries.sortedWith(compareBy<Map.Entry<String, Shown>> { it.value.day }.thenBy { it.value.count })
            .take(out.size - MAX).map { it.key }.forEach(out::remove)
        return out
    }

    fun counts(seen: Map<String, Shown>, now: Long): Map<String, Int> {
        val day = now / DAY_MS
        return seen.filterValues { day - it.day <= DAYS }.mapValues { it.value.count }
    }

    /** One `id count day` line a card, tab separated; a line that does not read is left out. */
    fun encode(seen: Map<String, Shown>): String = seen.entries.joinToString("\n") { "${it.key}\t${it.value.count}\t${it.value.day}" }

    fun decode(text: String?): Map<String, Shown> = text.orEmpty().split('\n').mapNotNull { line ->
        val parts = line.split('\t')
        if (parts.size != 3) return@mapNotNull null
        parts[0] to Shown(parts[1].toIntOrNull() ?: return@mapNotNull null, parts[2].toLongOrNull() ?: return@mapNotNull null)
    }.toMap()
}
