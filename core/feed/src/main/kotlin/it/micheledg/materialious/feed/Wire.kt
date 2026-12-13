package it.micheledg.materialious.feed

/**
 * How the profile travels through the account's keyValue store, the same way the web client stores it:
 * the canonical JSON is cut into 2000 character chunks held as `feedProfile.0 .. feedProfile.N-1`, and
 * `feedProfile.n` holds N. Every value is sealed with the account's master key by the caller; this object
 * deals only with the plain text of each row.
 */
object ProfileWire {
    const val PREFIX = "feedProfile"
    const val COUNT_KEY = "$PREFIX.n"

    fun chunkKey(i: Int) = "$PREFIX.$i"

    /** The plain rows for [json], by key: the chunks and the count. */
    fun rows(json: String): Map<String, String> {
        val chunks = Profiles.splitChunks(json)
        val out = LinkedHashMap<String, String>()
        chunks.forEachIndexed { i, c -> out[chunkKey(i)] = c }
        out[COUNT_KEY] = chunks.size.toString()
        return out
    }

    /** Every key a stored profile of [count] chunks occupies. */
    fun keys(count: Int): List<String> = (0 until count).map(::chunkKey) + COUNT_KEY

    /** The chunk count a stored `feedProfile.n` value says; null when absent or not a number. */
    fun count(plain: String?): Int? = plain?.trim()?.toIntOrNull()?.takeIf { it in 0..1000 }

    /** The JSON of a stored profile from its plain rows, or null when a chunk is missing. */
    fun assemble(count: Int, chunk: (Int) -> String?): String? {
        val parts = ArrayList<String>(count)
        for (i in 0 until count) parts.add(chunk(i) ?: return null)
        return Profiles.joinChunks(parts)
    }
}
