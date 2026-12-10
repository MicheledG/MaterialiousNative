package it.micheledg.materialious.player.captions

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** Parses YouTube's timed text, `fmt=json3` and `fmt=srv3`, into [CaptionEvent]s with word timings. */
object CaptionParser {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseJson3(text: String): List<CaptionEvent> {
        val events = json.parseToJsonElement(text).jsonObject["events"] as? JsonArray ?: return emptyList()
        return events.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val start = o["tStartMs"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null
            val duration = o["dDurationMs"]?.jsonPrimitive?.longOrNull ?: 0
            val segs = (o["segs"] as? JsonArray)?.mapNotNull { s ->
                val so = s as? JsonObject ?: return@mapNotNull null
                val t = so["utf8"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                CaptionSegment(start + (so["tOffsetMs"]?.jsonPrimitive?.longOrNull ?: 0), t)
            } ?: return@mapNotNull null
            CaptionEvent(start, start + duration, segs)
        }
    }

    private val paragraph = Regex("""<p\b([^>]*)>(.*?)</p>""", RegexOption.DOT_MATCHES_ALL)
    private val word = Regex("""<s\b([^>]*)>(.*?)</s>""", RegexOption.DOT_MATCHES_ALL)
    private val attr = Regex("""(\w+)="([^"]*)"""")

    fun parseSrv3(text: String): List<CaptionEvent> = paragraph.findAll(text).mapNotNull { m ->
        val attrs = attr.findAll(m.groupValues[1]).associate { it.groupValues[1] to it.groupValues[2] }
        val start = attrs["t"]?.toLongOrNull() ?: return@mapNotNull null
        val end = start + (attrs["d"]?.toLongOrNull() ?: 0)
        val body = m.groupValues[2]
        val words = word.findAll(body).map { w ->
            val a = attr.findAll(w.groupValues[1]).associate { it.groupValues[1] to it.groupValues[2] }
            CaptionSegment(start + (a["t"]?.toLongOrNull() ?: 0), unescape(w.groupValues[2]))
        }.toList()
        val segments = words.ifEmpty { listOf(CaptionSegment(start, unescape(body.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")))) }
        CaptionEvent(start, end, segments)
    }.toList()

    /** Picks the parser from the first characters. */
    fun parse(text: String): List<CaptionEvent> =
        if (text.trimStart().startsWith("{")) parseJson3(text) else parseSrv3(text)

    private fun unescape(s: String): String = s
        .replace("&amp;#39;", "'").replace("&#39;", "'").replace("&quot;", "\"")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
}
