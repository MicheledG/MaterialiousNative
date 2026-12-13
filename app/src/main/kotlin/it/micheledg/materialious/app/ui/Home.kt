package it.micheledg.materialious.app.ui

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.res.stringResource
import it.micheledg.materialious.R
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.data.HomeHidden
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.data.HomeFeedRanker
import it.micheledg.materialious.data.RankCandidate
import it.micheledg.materialious.data.RankOptions
import it.micheledg.materialious.data.RankSignals
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.VideoMenuEntry

/** The Home feed's order for a chip: the subscriptions and the recommendations through [HomeFeedRanker]. */
fun homeOrder(
    videos: List<FeedVideo>,
    recommendations: List<VideoItem>,
    home: HomeSignals,
    hidden: HomeHidden,
    filter: FeedFilter,
    nowSeconds: Long,
): List<RankCandidate> {
    val subs = videos.filter { filter.accepts(it, nowSeconds) }.map {
        RankCandidate(it.videoId, it.authorId, it.published, isShort = it.isShort, isLive = it.liveNow || it.isUpcoming)
    }
    val recs = recommendations.filter { filter.accepts(it.toFeedVideo(), nowSeconds) }.map {
        // A related item does not say it is a Short; a video of a minute or less is taken for one.
        val short = it.hiddenByHideShorts || it.lengthSeconds in 1..60
        RankCandidate(it.videoId, it.authorId, it.published, isShort = short, isLive = it.liveNow || it.isUpcoming, recommended = true)
    }
    val options = RankOptions(
        maxLive = if (filter == FeedFilter.Live) Int.MAX_VALUE else 1,
        allowShorts = filter == FeedFilter.Shorts,
    )
    val signals = RankSignals(home.watched, home.seen, hidden.videos.toSet(), hidden.channels)
    return HomeFeedRanker.rank(subs, recs, nowSeconds, signals, options)
}

/**
 * Home, the diversified feed: the subscriptions first, the recommendations laid in as they arrive, no channel
 * flooding the top. What is on screen keeps its place when the recommendations arrive; only what is below it moves.
 */
@Composable
fun HomeTab(
    settings: SyncedSettings,
    serverUrl: String,
    feed: FeedState,
    home: HomeSignals,
    hidden: HomeHidden,
    actions: ShellActions,
    grid: LazyGridState = rememberLazyGridState(),
    /** Epoch seconds the freshness is measured from; null reads the clock when the inputs change. */
    nowSeconds: Long? = null,
) {
    val instance = settings.feedInstance ?: serverUrl
    var filter by rememberSaveable { mutableStateOf(FeedFilter.All) }
    val items = remember(feed.videos, home.recommendations, settings.displayThumbnailAvatars) {
        val byId = LinkedHashMap<String, VideoItem>()
        feed.videos.forEach { byId[it.videoId] = it.toItem(settings.displayThumbnailAvatars) }
        home.recommendations.forEach { byId.putIfAbsent(it.videoId, it) }
        byId
    }
    val ranked = remember(feed.videos, home, hidden, filter) {
        homeOrder(feed.videos, home.recommendations, home, hidden, filter, nowSeconds ?: (System.currentTimeMillis() / 1000)).map { it.videoId }
    }
    val shown = remember(filter) { Shown() }
    val order = remember(ranked) {
        // Read without subscribing: the scroll position decides how much of the old order stays, it must not re-run this.
        val keep = Snapshot.withoutReadObservation {
            val info = grid.layoutInfo
            if (grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0) 0
            else (info.visibleItemsInfo.lastOrNull()?.index ?: 0) + 1
        }
        HomeFeedRanker.keepingPrefix(shown.ids, keep, ranked).also { shown.ids = it }
    }
    val cards = order.mapNotNull { id -> items[id]?.let { VideoCardModel.from(it, instance) } }
    val chips = FeedFilter.entries.filter { !settings.hideShorts || it != FeedFilter.Shorts }
    val notInterested = stringResource(R.string.home_not_interested)
    val dontRecommend = stringResource(R.string.home_dont_recommend_channel)
    val menu = remember(actions, notInterested, dontRecommend) {
        listOfNotNull(
            actions.onNotInterested?.let { f -> VideoMenuEntry(notInterested, Icons.Filled.VisibilityOff) { f(it) } },
            actions.onDontRecommendChannel?.let { f -> VideoMenuEntry(dontRecommend, Icons.Filled.Block) { f(it) } },
        )
    }
    // A narrow chip would page through the whole feed to fill the screen; it stops at 150 loaded videos.
    FeedContent(
        feed, cards, actions.onRefresh, { if (filter == FeedFilter.All || feed.videos.size < 150) actions.onLoadMore() },
        actions.video.withExtras(menu), grid = grid, filter = filter,
        filters = if (feed.videos.isEmpty()) emptyList() else chips, onFilter = { filter = it },
    )
}

/** The order on screen, kept between rankings. */
private class Shown { var ids: List<String> = emptyList() }
