package it.micheledg.materialious.data

import it.micheledg.materialious.network.youtube.WebSession
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Titles as their authors wrote them. Asked in English, YouTube answers lists with machine translations of foreign titles, and no
 * request option turns that off. It translates into a few languages only: a list asked for in Filipino keeps every original title.
 * So the lists are asked for in Filipino, and the fixed phrases around the titles (ages, counts, live states) are put back in
 * English before they are read. Same rules as `originalTitles.ts` in the web fork.
 */
internal object OriginalTitles {
    /** A language YouTube's texts exist in and its title translation does not. */
    private const val LIST_LANGUAGE = "fil"

    /** [session] with its requests asked for in the list language. */
    fun ask(session: WebSession): WebSession {
        val client = session.context["client"] as? JsonObject ?: return session
        val asked = JsonObject(client + ("hl" to JsonPrimitive(LIST_LANGUAGE)))
        return session.copy(context = JsonObject(session.context + ("client" to asked)))
    }

    /** [answer] with every phrase of YouTube's own in English; a phrase inside a longer text is the author's and stays. */
    fun inEnglish(answer: JsonObject): JsonObject = walk(answer) as JsonObject

    private fun walk(e: JsonElement): JsonElement = when (e) {
        is JsonArray -> JsonArray(e.map(::walk))
        is JsonObject -> JsonObject(e.mapValues { walk(it.value) })
        is JsonPrimitive -> if (e.isString) phrase(e.content).let { if (it === e.content) e else JsonPrimitive(it) } else e
    }

    private val UNITS = mapOf(
        "segundo" to "second", "minuto" to "minute", "oras" to "hour", "araw" to "day",
        "linggo" to "week", "buwan" to "month", "taon" to "year",
    )
    private val COUNTED = mapOf("panonood" to "views", "ang nanonood" to "watching", "ang naghihintay" to "waiting", "(na) video" to "videos")
    private val AGE = Regex("(Nai-stream )?(\\d+) (?:\\(na\\) )?(${UNITS.keys.joinToString("|")}) ang nakalipas")
    private val COUNT = Regex("(\\d[\\d.,]*[KMB]?)?( ?)(panonood|ang nanonood|ang naghihintay|\\(na\\) video)")
    private val START = Regex("(Naka-iskedyul para sa|Magpe-premiere(?: sa)?) (\\d.*)")
    /** No phrase is longer than a scheduled start; titles and descriptions mostly are, and are not looked at. */
    private const val LONGEST = 60

    /** [text] in English when the whole of it is one of YouTube's phrases, else [text] itself. */
    fun phrase(text: String): String {
        if (text.length > LONGEST) return text
        AGE.matchEntire(text)?.destructured?.let { (streamed, count, unit) ->
            return "${if (streamed.isEmpty()) "" else "Streamed "}$count ${UNITS[unit]}${if (count == "1") "" else "s"} ago"
        }
        COUNT.matchEntire(text)?.destructured?.let { (count, space, noun) ->
            val word = COUNTED.getValue(noun)
            return "$count$space${if (count == "1") word.removeSuffix("s") else word}"
        }
        START.matchEntire(text)?.destructured?.let { (event, at) ->
            return "${if (event.startsWith("Naka")) "Scheduled for" else "Premieres"} $at"
        }
        return when (text) {
            "Walang panonood" -> "No views"
            "Nalalapit" -> "Upcoming"
            else -> text
        }
    }

    private val MORE = Regex(" at (\\d+) pa$")
    private val LAST_AT = Regex(" at (?!.* at )")

    /** The names of a video made by several channels: "A at B", "A at 2 pa" to "A and B", "A and 2 more". */
    fun jointByline(text: String): String = LAST_AT.replaceFirst(MORE.replace(text, " and $1 more"), " and ")
}
