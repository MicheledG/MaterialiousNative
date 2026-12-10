package it.micheledg.materialious.player.captions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionRulesTest {
    private fun track(lang: String, auto: Boolean = false, translatable: Boolean = true) =
        CaptionTrackInfo("https://t/?lang=$lang${if (auto) "&kind=asr" else ""}", lang, lang, auto, translatable)

    private val enUploaded = track("en")
    private val enAuto = track("en", auto = true)
    private val itAuto = track("it", auto = true)
    private val deUploaded = track("de")

    @Test
    fun `an Italian video gets no captions by default`() {
        assertEquals(CaptionChoice.Off, CaptionRules.DEFAULT.choose("it", listOf(itAuto, enUploaded)))
    }

    @Test
    fun `any other language gets English, uploaded before automatic`() {
        val rules = CaptionRules.DEFAULT
        assertEquals(CaptionChoice.Track(enUploaded), rules.choose("en", listOf(enAuto, enUploaded)))
        assertEquals(CaptionChoice.Track(enAuto), rules.choose("en", listOf(enAuto)))
        assertEquals(CaptionChoice.Track(enUploaded), rules.choose(null, listOf(deUploaded, enUploaded)))
    }

    @Test
    fun `a video without English is machine translated from an uploaded track first`() {
        val rules = CaptionRules(rules = listOf(CaptionRule(videoLanguage = "*", captions = "on", language = "en", prefer = "uploaded", translate = true)))
        val choice = rules.choose("de", listOf(track("de", auto = true), deUploaded)) as CaptionChoice.Track
        assertEquals("de", choice.track.languageCode)
        assertEquals(false, choice.track.isAuto)
        assertEquals("en", choice.track.translatedTo)
    }

    @Test
    fun `no translation when the rule forbids it or the track cannot be translated`() {
        val noTranslate = CaptionRules(rules = listOf(CaptionRule(translate = false)))
        assertEquals(CaptionChoice.Off, noTranslate.choose("de", listOf(deUploaded)))
        assertEquals(CaptionChoice.Off, CaptionRules.DEFAULT.choose("de", listOf(track("de", translatable = false))))
        // The web's default does not translate.
        assertEquals(CaptionChoice.Off, CaptionRules.DEFAULT.choose("de", listOf(deUploaded)))
    }

    @Test
    fun `a rule can prefer automatic captions and another language`() {
        val rules = CaptionRules(rules = listOf(CaptionRule(videoLanguage = "*", captions = "on", language = "it", prefer = "auto")))
        val itUploaded = track("it")
        assertEquals(CaptionChoice.Track(itAuto), rules.choose("it", listOf(itUploaded, itAuto)))
    }

    @Test
    fun `region suffixes are ignored`() {
        val tracks = listOf(track("en-GB"))
        assertEquals(CaptionChoice.Track(tracks[0]), CaptionRules.DEFAULT.choose("en-US", tracks))
        assertEquals(CaptionChoice.Off, CaptionRules.DEFAULT.choose("it-IT", tracks))
    }

    @Test
    fun `turning captions on by hand on an Italian video offers the first on rule`() {
        val choice = CaptionRules.DEFAULT.pick("it", listOf(itAuto, enUploaded))
        assertEquals(CaptionChoice.Track(enUploaded), choice)
    }

    @Test
    fun `the spoken language is the automatic track's, else the audio track's`() {
        assertEquals("it", CaptionRules.spokenLanguage(listOf(enUploaded, itAuto)))
        assertEquals("fr", CaptionRules.spokenLanguage(listOf(enUploaded), "fr.4"))
        assertEquals(null, CaptionRules.spokenLanguage(emptyList()))
    }

    @Test
    fun `the keyValue JSON round trips and bad input falls back to the defaults`() {
        val json = CaptionRules.DEFAULT.toJson()
        assertEquals("""{"v":1,"rules":[{"match":"it","action":"off"},{"match":"*","action":"uploaded","lang":"en"}]}""", json)
        assertEquals(CaptionRules.DEFAULT, CaptionRules.fromJson(json))
        assertEquals(CaptionRules.DEFAULT, CaptionRules.fromJson("not json"))
        assertEquals(CaptionRules.DEFAULT, CaptionRules.fromJson(null))
        val custom = """{"v":1,"rules":[{"match":"*","action":"off"}]}"""
        assertEquals(CaptionChoice.Off, CaptionRules.fromJson(custom).choose("en", listOf(enUploaded)))
        assertEquals("captionRules", CaptionRules.KEY)
    }
}
