package it.micheledg.materialious.network

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The vectors are those of the web's `test/captions.test.ts` (`normalizeCaptionRules`) and docs/CAPTIONS.md. */
class CaptionRulesDocumentTest {
    private val webDefault = """{"v":1,"rules":[{"match":"it","action":"off"},{"match":"*","action":"uploaded","lang":"en"}]}"""

    @Test fun `the default is the one the web documents and serializes to its exact text`() {
        assertEquals(webDefault, CaptionRulesDocument.DEFAULT.toJson())
        assertEquals(CaptionRulesDocument.DEFAULT, CaptionRulesDocument.fromJson(webDefault))
    }

    @Test fun `unreadable input reads as the default`() {
        assertEquals(CaptionRulesDocument.DEFAULT, CaptionRulesDocument.fromJson("{"))
        assertEquals(CaptionRulesDocument.DEFAULT, CaptionRulesDocument.fromJson(null))
        assertEquals(CaptionRulesDocument.DEFAULT, CaptionRulesDocument.fromJson("""{"v":1}"""))
    }

    @Test fun `junk entries are dropped like the web does`() {
        val doc = CaptionRulesDocument.fromJson(
            """{"v":1,"rules":[{"match":"IT-it","action":"off","lang":"xx"},{"match":"fr","action":"bogus"},{"match":"fr","action":"auto"},3]}""",
        )
        assertEquals(listOf(CaptionRuleSpec("it", CaptionAction.Off)), doc.rules)
        assertEquals("""{"v":1,"rules":[{"match":"it","action":"off"}]}""", doc.toJson())
        assertEquals(emptyList<CaptionRuleSpec>(), CaptionRulesDocument.fromJson("""{"v":1,"rules":[]}""").rules)
    }

    @Test fun `languages are reduced to the primary subtag`() {
        val doc = CaptionRulesDocument.fromJson("""{"v":1,"rules":[{"match":"de","action":"translate","lang":"a.en-US"}]}""")
        assertEquals(CaptionRuleSpec("de", CaptionAction.Translate, "en"), doc.rules.single())
    }

    @Test fun `a document survives a trip through the encrypted account route`() {
        val key = ByteArray(32) { (it * 3).toByte() }
        val sealed = SyncedSettings.encrypt(webDefault, key)
        val server = MockWebServer()
        try {
            server.enqueue(MockResponse().setResponseCode(200))
            server.enqueue(MockResponse().setBody("""{"valueCipher":"${sealed.cipher}","valueNonce":"${sealed.nonce}"}"""))
            val client = AccountClient(server.url("/").toString(), "tok")
            client.setKeyValue("captionRules", sealed)
            val post = server.takeRequest()
            assertEquals("POST", post.method)
            assertEquals("/api/user/keyValue/captionRules", post.path)
            assertEquals("Bearer tok", post.getHeader("Authorization"))
            assertTrue(post.body.readUtf8().contains("valueCipher"))
            val back = client.keyValue("captionRules")!!
            assertEquals(webDefault, SyncedSettings.decrypt(back, key))
        } finally {
            server.shutdown()
        }
    }

    @Test fun `a wrong key does not open a stored value`() {
        val sealed = SyncedSettings.encrypt("true", ByteArray(32) { 1 })
        assertNull(SyncedSettings.decrypt(sealed, ByteArray(32) { 2 }))
    }

    @Test fun `the web's text forms map onto the synced settings`() {
        val s = SyncedSettings.fromRaw(
            mapOf(
                "defaultQuality" to "720", "autoplayNextByDefault" to "true", "defaultPlaybackSpeed" to "1.25",
                "savePlaybackPosition" to "false", "sponsorBlock" to "false", "deArrowEnabled" to "true", "deArrowTitlesOnly" to "false",
                "sponsorBlockDisplayToast" to "true", "subtitleSettings" to """{"fontSize":3}""",
            ),
        )
        assertEquals(720, s.defaultQuality)
        assertTrue(s.autoplayNext)
        assertEquals(1.25f, s.defaultPlaybackSpeed)
        assertFalse(s.savePlaybackPosition)
        assertFalse(s.sponsorBlock)
        assertTrue(s.deArrowEnabled)
        assertFalse(s.deArrowTitlesOnly)
        assertTrue(s.sponsorBlockDisplayToast)
        assertEquals("""{"fontSize":3}""", s.subtitleSettings)
        val d = SyncedSettings.fromRaw(emptyMap())
        assertEquals(1f, d.defaultPlaybackSpeed)
        assertTrue(d.savePlaybackPosition)
        assertTrue(d.sponsorBlock)
        assertNull(d.defaultQuality)
        assertEquals(null, SyncedSettings.fromRaw(mapOf("defaultQuality" to "auto")).defaultQuality)
    }
}
