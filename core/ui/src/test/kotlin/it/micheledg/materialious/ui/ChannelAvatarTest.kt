package it.micheledg.materialious.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import it.micheledg.materialious.data.Fixtures
import it.micheledg.materialious.data.SearchItem
import it.micheledg.materialious.ui.shots.installFakeImages
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w400dp-h800dp-xxhdpi")
class ChannelAvatarTest {
    @get:Rule val rule = createComposeRule()
    @Before fun images() = installFakeImages()

    private val model = Fixtures.searchAll.filterIsInstance<SearchItem.Video>().first()
        .let { VideoCardModel.from(it.video, "https://yt.example") }.copy(channel = "Zed", avatarUrl = null)

    private fun show(known: KnownAvatars) = rule.setContent {
        CompositionLocalProvider(LocalKnownAvatars provides known) { VideoCard(model, VideoActions(onOpen = {}, onOpenChannel = {})) }
    }

    private val urls = mapOf(model.channelId to "/ggpht/a")

    @Test fun aKnownPictureTakesThePlaceOfTheLetter() {
        show(KnownAvatars({ urls }, "https://yt.example"))
        rule.onNodeWithText("Z", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun theSettingKeepsTheLetterOnCards() {
        show(KnownAvatars({ urls }, "https://yt.example", onCards = false))
        rule.onNodeWithText("Z", useUnmergedTree = true).assertExists()
    }
}
