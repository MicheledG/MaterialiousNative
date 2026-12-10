package it.micheledg.materialious.sabr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** Mirrors `test/sabr-request.test.ts` of the web client: the signed query is left exactly as it came. */
class SabrUrlTest {
    private val signed = "https://rr2---sn-abc.googlevideo.com/videoplayback?sabr=1&expire=1796747081&c=WEB&cver=2.20261206.00.00&sparams=expire,ei,sabr&sig=abc%3D%3D"

    @Test
    fun `the address carries the nonce and the UMP flags`() {
        val url = SabrUrl.streamingUrl(signed, "abcdefghijklmnop")
        assertEquals("abcdefghijklmnop", SabrUrl.param(url, "cpn"))
        assertEquals("1", SabrUrl.param(url, "ump"))
        assertEquals("1", SabrUrl.param(url, "sip"))
        assertEquals("abc%3D%3D", SabrUrl.param(url, "sig"))
        assertEquals("1796747081", SabrUrl.param(url, "expire"))
    }

    @Test
    fun `sparams is left exactly as signed, commas included`() {
        val url = SabrUrl.streamingUrl(signed, "abcdefghijklmnop")
        assertEquals("expire,ei,sabr", SabrUrl.param(url, "sparams"))
        assertFalse(url.contains(",cpn"))
        assertFalse(url.contains("%2C"))
    }

    @Test
    fun `building the address twice gives the same address`() {
        val once = SabrUrl.streamingUrl(signed, "abcdefghijklmnop")
        assertEquals(once, SabrUrl.streamingUrl(once, "abcdefghijklmnop"))
    }

    @Test
    fun `the request number replaces itself and keeps the rest byte for byte`() {
        val a = SabrUrl.withParam(signed, "rn", "0")
        val b = SabrUrl.withParam(a, "rn", "1")
        assertEquals(signed + "&rn=1", b)
    }

    @Test
    fun `a missing query gets one`() {
        assertEquals("https://x/videoplayback?rn=3", SabrUrl.withParam("https://x/videoplayback", "rn", "3"))
        assertNull(SabrUrl.param("https://x/videoplayback", "rn"))
    }

    @Test
    fun `the next fallback host comes from fvip and mn`() {
        val url = "https://rr3---sn-aaa.googlevideo.com/videoplayback?fvip=4&mn=sn-aaa,sn-bbb,sn-ccc&sabr=1"
        val next = SabrUrl.nextFallbackUrl(url)!!
        assertEquals("https://rr4---sn-bbb.googlevideo.com/videoplayback?fvip=4&mn=sn-aaa,sn-bbb,sn-ccc&sabr=1&fallback_count=1", next)
        val after = SabrUrl.nextFallbackUrl(next)!!
        assertEquals("https://rr4---sn-ccc.googlevideo.com/videoplayback?fvip=4&mn=sn-aaa,sn-bbb,sn-ccc&sabr=1&fallback_count=2", after)
        assertNull(SabrUrl.nextFallbackUrl(after))
    }
}
