package it.micheledg.materialious.player.ui

import androidx.test.core.app.ApplicationProvider
import it.micheledg.materialious.network.SponsorBlockCategories
import it.micheledg.materialious.player.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private val english = mapOf(
    "sponsor" to "Sponsor", "selfpromo" to "Unpaid or self promotion", "interaction" to "Interaction reminder (subscribe)",
    "intro" to "Intermission or intro animation", "outro" to "Endcards or credits", "preview" to "Preview or recap",
    "filler" to "Filler tangent or jokes", "music_offtopic" to "Non-music part",
)
private val italian = mapOf(
    "sponsor" to "Sponsor", "selfpromo" to "Autopromozione", "interaction" to "Promemoria di interazione (iscriviti)",
    "intro" to "Intermezzo o animazione di intro", "outro" to "Schermate finali o titoli di coda", "preview" to "Anteprima o riepilogo",
    "filler" to "Digressioni e battute", "music_offtopic" to "Parte non musicale",
)

private fun check(names: Map<String, String>, skipped: String, skip: String) {
    val res = ApplicationProvider.getApplicationContext<android.content.Context>().resources
    assertEquals(SponsorBlockCategories.LISTED.toSet(), names.keys)
    names.forEach { (key, name) ->
        assertEquals(name, categoryLabel(res, key))
        assertNotEquals(key, categoryLabel(res, key).takeIf { it == key && key != "sponsor" })
        assertEquals("$skipped$name", res.getString(R.string.sponsorblock_skipped, categoryLabel(res, key)))
        assertEquals("$skip$name", res.getString(R.string.sponsorblock_skip, categoryLabel(res, key)))
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CategoryLabelEnglishTest {
    @Test fun `the notice and the button name the category as the settings rows do`() = check(english, "Skipped: ", "Skip: ")
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "it")
class CategoryLabelItalianTest {
    @Test fun `the notice and the button name the category in Italian`() = check(italian, "Saltato: ", "Salta: ")
}
