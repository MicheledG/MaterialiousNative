package it.micheledg.materialious.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SponsorBlockCategoriesTest {
    @Test fun `never set gives the three automatic defaults`() {
        val want = mapOf("sponsor" to SponsorChoice.Automatic, "selfpromo" to SponsorChoice.Automatic, "interaction" to SponsorChoice.Automatic)
        assertEquals(want, SponsorBlockCategories.parse(null))
        assertEquals(want, SponsorBlockCategories.parse(""))
        assertEquals(want, SponsorBlockCategories.parse("oops"))
    }

    @Test fun `the web document reads back with timeline kept as its own choice`() {
        val m = SponsorBlockCategories.parse("""{"sponsor":"automatic","intro":"manual","outro":"timeline"}""")
        assertEquals(mapOf("sponsor" to SponsorChoice.Automatic, "intro" to SponsorChoice.Manual, "outro" to SponsorChoice.Timeline), m)
    }

    @Test fun `an object emptied on purpose is everything off`() {
        assertTrue(SponsorBlockCategories.parse("{}").isEmpty())
    }

    @Test fun `writing one row keeps timeline entries and unknown categories`() {
        val before = """{"sponsor":"automatic","outro":"timeline","poi_highlight":"manual"}"""
        assertEquals(
            """{"sponsor":"automatic","outro":"timeline","poi_highlight":"manual","intro":"manual"}""",
            SponsorBlockCategories.with(before, "intro", SponsorChoice.Manual),
        )
        assertEquals("""{"outro":"timeline","poi_highlight":"manual"}""", SponsorBlockCategories.with(before, "sponsor", SponsorChoice.Off))
        assertEquals("""{"sponsor":"manual","outro":"timeline","poi_highlight":"manual"}""", SponsorBlockCategories.with(before, "sponsor", SponsorChoice.Manual))
    }

    @Test fun `the first write from nothing keeps the defaults of the other rows`() {
        assertEquals(
            """{"sponsor":"automatic","selfpromo":"manual","interaction":"automatic"}""",
            SponsorBlockCategories.with(null, "selfpromo", SponsorChoice.Manual),
        )
        assertEquals("""{"selfpromo":"automatic","interaction":"automatic"}""", SponsorBlockCategories.with("", "sponsor", SponsorChoice.Off))
    }

    @Test fun `every listed category is unique`() {
        assertEquals(SponsorBlockCategories.LISTED.size, SponsorBlockCategories.LISTED.toSet().size)
    }
}
