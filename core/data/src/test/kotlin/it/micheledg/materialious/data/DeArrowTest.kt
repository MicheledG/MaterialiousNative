package it.micheledg.materialious.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeArrowTest {
    private val body = """{"titles":[
        {"title":"Original title","original":true,"votes":0,"locked":false},
        {"title":">Better title","original":false,"votes":2,"locked":false}],
      "thumbnails":[{"timestamp":null,"original":true,"votes":0,"locked":false},{"timestamp":12.5,"original":false,"votes":1,"locked":false}]}"""

    @Test fun `picks the first accepted title and thumbnail, stripping the marker`() {
        val b = DeArrowClient.parse(body, "abc", "https://thumb.example", thumbnails = true)!!
        assertEquals("Better title", b.title)
        assertEquals("https://thumb.example/api/v1/getThumbnail?videoID=abc&time=12.5", b.thumbnailUrl)
    }

    @Test fun `titles only leaves the thumbnail`() {
        assertNull(DeArrowClient.parse(body, "abc", "https://thumb.example", thumbnails = false)!!.thumbnailUrl)
    }

    @Test fun `nothing accepted or unreadable is null`() {
        assertNull(DeArrowClient.parse("""{"titles":[{"title":"x","original":true,"votes":0,"locked":false}],"thumbnails":[]}""", "a", "https://t", true))
        assertNull(DeArrowClient.parse("nope", "a", "https://t", true))
    }

    @Test fun `a video without branding is answered null and remembered`() = kotlinx.coroutines.test.runTest {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(404))
        server.start()
        val client = DeArrowClient(okhttp3.OkHttpClient(), server.url("/").toString(), "https://t.example", thumbnails = true)
        assertNull(client.branding("abc"))
        assertNull(client.branding("abc"))
        assertEquals(1, server.requestCount)
        server.shutdown()
    }
}
