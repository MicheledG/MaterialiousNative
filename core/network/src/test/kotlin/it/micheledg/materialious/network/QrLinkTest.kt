package it.micheledg.materialious.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrLinkTest {
    private val accepted = listOf("https://yt.miro.micheledg.it")

    @Test
    fun `an address built for a code reads back as the same kind and code`() {
        val address = QrLink.build("https://yt.miro.micheledg.it/", LinkKind.SignIn, "k7m2-q9xa")
        assertEquals("https://yt.miro.micheledg.it/link?c=K7M2Q9XA&k=q", address)
        val t = QrLink.parse(address)!!
        assertEquals(LinkKind.SignIn, t.kind)
        assertEquals("K7M2Q9XA", t.code)
        assertEquals(LinkKind.Remote, QrLink.parse("?c=0123ABCD&k=p")!!.kind)
    }

    @Test
    fun `look-alike letters fold the way the servers read them`() {
        // O is 0 and I, L are 1: the code alphabet has none of them.
        assertEquals("01110111", QrLink.normalizeCode("o1lI-0l11"))
        assertEquals("01110111", QrLink.parse("c=OIL1-0I11&k=q")!!.code)
    }

    @Test
    fun `a wrong kind, a short code, an excluded letter or a missing field is no link`() {
        assertNull(QrLink.parse("c=K7M2Q9XA&k=x"))
        assertNull(QrLink.parse("c=K7M2Q9XA"))
        assertNull(QrLink.parse("k=q"))
        assertNull(QrLink.parse("c=K7M2Q9X&k=q"))
        assertNull(QrLink.parse("c=K7M2Q9XAB&k=q"))
        // U is not in the alphabet.
        assertNull(QrLink.parse("c=K7M2Q9XU&k=q"))
    }

    @Test
    fun `a code is shown in two groups of four`() {
        assertEquals("K7M2-Q9XA", QrLink.format("K7M2Q9XA"))
        assertEquals("K7M", QrLink.format("K7M"))
    }

    @Test
    fun `a link of an accepted server is received with its origin`() {
        val link = QrLink.receive("https://yt.miro.micheledg.it/link?c=K7M2Q9XA&k=q", accepted)!!
        assertEquals("https://yt.miro.micheledg.it", link.origin)
        assertEquals(LinkKind.SignIn, link.target.kind)
        assertNotNull(QrLink.receive("https://YT.Miro.MicheleDG.it:443/link/?k=p&c=K7M2Q9XA#frag", accepted))
    }

    @Test
    fun `a link of any other server, scheme, port or path is ignored`() {
        val ok = "c=K7M2Q9XA&k=q"
        assertNull(QrLink.receive("https://evil.example.org/link?$ok", accepted))
        assertNull(QrLink.receive("https://yt.miro.micheledg.it.evil.example.org/link?$ok", accepted))
        assertNull(QrLink.receive("http://yt.miro.micheledg.it/link?$ok", accepted))
        assertNull(QrLink.receive("https://yt.miro.micheledg.it:8443/link?$ok", accepted))
        assertNull(QrLink.receive("https://yt.miro.micheledg.it/watch?$ok", accepted))
        assertNull(QrLink.receive("https://yt.miro.micheledg.it/link/x?$ok", accepted))
        assertNull(QrLink.receive("not an address", accepted))
        assertNull(QrLink.receive("https://yt.miro.micheledg.it/link?$ok", emptyList()))
    }

    @Test
    fun `a signed-in server with its own port is accepted only on that port`() {
        val mine = listOf("http://nas.local:3000")
        assertNotNull(QrLink.receive("http://nas.local:3000/link?c=K7M2Q9XA&k=q", mine))
        assertNull(QrLink.receive("http://nas.local/link?c=K7M2Q9XA&k=q", mine))
    }

    @Test
    fun `origins compare without case or a default port`() {
        assertEquals("https://a.b", QrLink.originOf("HTTPS://A.B:443/x?y"))
        assertEquals("http://a.b:3000", QrLink.originOf("http://a.b:3000"))
        assertNull(QrLink.originOf("a.b"))
    }

    @Test
    fun `the code never reaches a log through toString`() {
        val link = QrLink.receive("https://yt.miro.micheledg.it/link?c=K7M2Q9XA&k=q", accepted)!!
        assertFalse(link.toString().contains("K7M2"))
        assertFalse(link.target.toString().contains("K7M2"))
        assertTrue(link.toString().contains("SignIn"))
    }
}
