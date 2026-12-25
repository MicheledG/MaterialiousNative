package it.micheledg.materialious.app.link

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** The manifest has to claim every address the parser understands, or the system never offers it to the app. */
class ManifestLinksTest {
    private class Filter(val schemes: Set<String>, val hosts: Set<String>, val prefixes: List<String>)

    private val filters: List<Filter> by lazy {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }
        val doc = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }.newDocumentBuilder().parse(manifest)
        val out = mutableListOf<Filter>()
        val nodes = doc.getElementsByTagName("intent-filter")
        for (i in 0 until nodes.length) {
            val f = nodes.item(i) as Element
            val actions = f.getElementsByTagName("action").let { a -> (0 until a.length).map { (a.item(it) as Element).getAttribute("android:name") } }
            if ("android.intent.action.VIEW" !in actions) continue
            val data = f.getElementsByTagName("data").let { d -> (0 until d.length).map { d.item(it) as Element } }
            out += Filter(
                data.map { it.getAttribute("android:scheme") }.filter { it.isNotEmpty() }.toSet(),
                data.map { it.getAttribute("android:host") }.filter { it.isNotEmpty() }.toSet(),
                data.map { it.getAttribute("android:pathPrefix") }.filter { it.isNotEmpty() },
            )
        }
        out
    }

    private fun claimed(address: String): Boolean {
        val uri = java.net.URI(address)
        return filters.any { f ->
            uri.scheme in f.schemes && uri.host in f.hosts && f.prefixes.any { uri.rawPath.startsWith(it) }
        }
    }

    private val understood = listOf(
        "watch?v=dQw4w9WgXcQ", "shorts/dQw4w9WgXcQ", "live/dQw4w9WgXcQ", "embed/dQw4w9WgXcQ", "v/dQw4w9WgXcQ",
        "playlist?list=PLabc123", "results?search_query=synth+repair", "hashtag/synth", "@handle", "@handle/videos", "channel/UCabcdefghijklmnopqrstuv", "c/name", "user/name",
    )

    @Test
    fun `every kind of address the parser understands is claimed on every youtube host over https and http`() {
        for (scheme in listOf("https", "http")) {
            for (host in listOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtube-nocookie.com", "www.youtube-nocookie.com")) {
                for (path in understood) {
                    val address = "$scheme://$host/$path"
                    if (YouTubeLink.parse(address) != null) assertTrue("$address is not claimed by the manifest", claimed(address))
                }
            }
            val short = "$scheme://youtu.be/dQw4w9WgXcQ?t=42"
            assertTrue(YouTubeLink.parse(short) != null)
            assertTrue("$short is not claimed by the manifest", claimed(short))
        }
    }

    @Test
    fun `the parser really understands the samples, so the test above is not empty`() {
        val parsed = understood.count { YouTubeLink.parse("https://www.youtube.com/$it") != null }
        assertTrue("only $parsed of ${understood.size} samples parse", parsed >= 12)
    }

    @Test
    fun `the link path of the default server is claimed with autoVerify and nothing wider`() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifest)
        val nodes = doc.getElementsByTagName("intent-filter")
        val ours = (0 until nodes.length).map { nodes.item(it) as Element }.filter { f ->
            val d = f.getElementsByTagName("data")
            (0 until d.length).any { (d.item(it) as Element).getAttribute("android:host") == "yt.miro.micheledg.it" }
        }
        org.junit.Assert.assertEquals(1, ours.size)
        val filter = ours.single()
        org.junit.Assert.assertEquals("true", filter.getAttribute("android:autoVerify"))
        val data = filter.getElementsByTagName("data").item(0) as Element
        org.junit.Assert.assertEquals("https", data.getAttribute("android:scheme"))
        org.junit.Assert.assertEquals("/link", data.getAttribute("android:path"))
        org.junit.Assert.assertEquals("", data.getAttribute("android:pathPrefix"))
        org.junit.Assert.assertEquals(it.micheledg.materialious.app.DEFAULT_SERVER, "https://" + data.getAttribute("android:host"))
    }

    // Recreating the activity would take the player page away while the sound goes on.
    @Test fun `a theme, text size, language or keyboard change keeps the activity`() {
        val manifest = listOf("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml").map(::File).first { it.exists() }
        val handled = Regex("android:configChanges=\"([^\"]+)\"").find(manifest.readText())!!.groupValues[1].split('|')
        val needed = listOf("uiMode", "fontScale", "density", "locale", "layoutDirection", "keyboard")
        assertTrue("not handled: ${needed - handled.toSet()}", handled.containsAll(needed))
    }
}
