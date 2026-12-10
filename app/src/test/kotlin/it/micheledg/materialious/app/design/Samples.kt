package it.micheledg.materialious.app.design

import android.content.Context
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.test.FakeImageLoaderEngine
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.profiles.Profile
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.InvidiousLink
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.network.Thumbnail

/** Fictional people and videos only. */
object Samples {
    val michele = Profile("p1", "Michele", "michele", "https://yt.miro.micheledg.it", 0)
    val ro = Profile("p2", "Ro", "ro", "https://yt.miro.micheledg.it", 0)
    val tablet = Profile("p3", "Living room", "family", "https://yt.miro.micheledg.it", 0, pin = it.micheledg.materialious.app.profiles.PinRecord("", "", 1))
    val profiles = listOf(michele, ro, tablet)

    val settings = SyncedSettings(invidiousLink = InvidiousLink("michele", "SID=x", "https://yt.miro.micheledg.it"))

    private val titles = listOf(
        "Restoring a 1970s synthesizer from a flea market" to "Workshop Notes",
        "Why the tide table lies: harbour hydrology explained" to "Coastal Lab",
        "Sourdough at altitude, six months of failures" to "Flour & Fire",
        "A walking tour of the Dolomites' abandoned railway" to "Slow Trails",
        "Live: night shift at the observatory" to "Dome Cam",
        "Learning Rust by rewriting a coreutils clone" to "Byte by Byte",
    )
    private val palette = listOf(0xFF6750A4, 0xFF006A6A, 0xFF8C4A00, 0xFF2E6B3A, 0xFF9C2C5C, 0xFF305F9E)

    fun url(i: Int) = "https://yt.miro.micheledg.it/vi/sample$i/mqdefault.jpg"

    val videos = titles.mapIndexed { i, (t, a) ->
        FeedVideo(
            videoId = "sample$i", title = t, author = a, authorId = "UC$i",
            lengthSeconds = if (i == 4) 0 else 300 + i * 611, viewCount = (1_200L * (i + 1) * (i + 1)) + 37,
            publishedText = listOf("2 hours ago", "1 day ago", "3 days ago", "1 week ago", "Streamed 5 hours ago", "2 weeks ago")[i],
            liveNow = i == 4,
            videoThumbnails = listOf(Thumbnail("medium", url(i), 320, 180)),
        )
    }

    val feed = FeedState(videos = videos, endReached = false)

    /** Thumbnails are coloured blocks: the shots judge layout, not network images. */
    fun fakeImages(context: Context) {
        val engine = FakeImageLoaderEngine.Builder().also { b ->
            palette.forEachIndexed { i, c -> b.intercept(url(i), ColorImage(c.toInt().let { it or 0xFF000000.toInt() }, 320, 180)) }
        }.build()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components { add(engine) }.build())
    }
}
