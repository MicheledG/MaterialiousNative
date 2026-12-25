package it.micheledg.materialious.data

import it.micheledg.materialious.network.youtube.WebSession
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class OriginalTitlesTest {
    @Test fun `YouTube's own phrases are English again`() {
        mapOf(
            "1 araw ang nakalipas" to "1 day ago",
            "4 (na) linggo ang nakalipas" to "4 weeks ago",
            "Nai-stream 5 oras ang nakalipas" to "Streamed 5 hours ago",
            "452,601,366 panonood" to "452,601,366 views",
            "1 panonood" to "1 view",
            "3.2K panonood" to "3.2K views",
            "Walang panonood" to "No views",
            " ang nanonood" to " watching",
            "7.6K ang nanonood" to "7.6K watching",
            "2 ang naghihintay" to "2 waiting",
            "Naka-iskedyul para sa 12/28/26, 20:00" to "Scheduled for 12/28/26, 20:00",
            "Nalalapit" to "Upcoming",
        ).forEach { (from, to) -> assertEquals(to, OriginalTitles.phrase(from)) }
    }

    @Test fun `a phrase inside a title stays as its author wrote it`() {
        listOf("Ang 3 araw ang nakalipas", "Live at Wembley", "Il micro-drama del Campo Largo, presto su Mediaset")
            .forEach { assertEquals(it, OriginalTitles.phrase(it)) }
    }

    @Test fun `an answer is rewritten at every depth and keeps the rest`() {
        val answer = Json.parseToJsonElement("""{"a":[{"text":"2 oras ang nakalipas","n":2}],"b":null}""").jsonObject
        assertEquals("""{"a":[{"text":"2 hours ago","n":2}],"b":null}""", OriginalTitles.inEnglish(answer).toString())
    }

    @Test fun `the session asks in the list language and changes nothing else`() {
        val context = Json.parseToJsonElement("""{"client":{"hl":"en","gl":"IT"},"user":{}}""").jsonObject
        val asked = OriginalTitles.ask(WebSession("WEB", "2.0", "v", context))
        assertEquals("""{"client":{"hl":"fil","gl":"IT"},"user":{}}""", asked.context.toString())
    }

    @Test fun `the names of a joint video are joined in English`() {
        assertEquals("NASA and NASA Johnson", OriginalTitles.jointByline("NASA at NASA Johnson"))
        assertEquals("Sky Sport F1 and 2 more", OriginalTitles.jointByline("Sky Sport F1 at 2 pa"))
        assertEquals("Geopop", OriginalTitles.jointByline("Geopop"))
    }
}
