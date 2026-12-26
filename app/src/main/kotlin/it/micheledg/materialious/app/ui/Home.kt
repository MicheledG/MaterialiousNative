package it.micheledg.materialious.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import it.micheledg.materialious.R
import it.micheledg.materialious.BuildConfig
import it.micheledg.materialious.app.data.FEED_NARROW_MAX
import it.micheledg.materialious.app.data.FeedState
import it.micheledg.materialious.app.data.HomeSignals
import it.micheledg.materialious.app.data.Recommendation
import it.micheledg.materialious.app.data.toHomeItem
import it.micheledg.materialious.data.VideoItem
import it.micheledg.materialious.app.data.HomeLog
import it.micheledg.materialious.feed.Chips
import it.micheledg.materialious.feed.Home
import it.micheledg.materialious.feed.HomeBlock
import it.micheledg.materialious.feed.HomeItem
import it.micheledg.materialious.feed.HomeRecommendation
import it.micheledg.materialious.feed.HiddenKind
import it.micheledg.materialious.feed.PhraseKind
import it.micheledg.materialious.feed.Priority
import it.micheledg.materialious.feed.Ranker
import it.micheledg.materialious.feed.Profiles
import it.micheledg.materialious.feed.Section
import it.micheledg.materialious.feed.Shelves
import it.micheledg.materialious.feed.Source
import it.micheledg.materialious.network.FeedVideo
import it.micheledg.materialious.network.SyncedSettings
import it.micheledg.materialious.settings.ChannelChoice
import it.micheledg.materialious.settings.FeedGroup
import it.micheledg.materialious.settings.GroupEditor
import it.micheledg.materialious.ui.ShortCard
import it.micheledg.materialious.ui.VideoActions
import it.micheledg.materialious.ui.VideoCard
import it.micheledg.materialious.ui.VideoCardModel
import it.micheledg.materialious.ui.VideoMenuEntry
import kotlinx.coroutines.delay

/** One chip of the Home row: a filter of the loaded videos, or a group of channels. */
sealed interface HomeChip {
    data class Filter(val filter: FeedFilter) : HomeChip
    data class Group(val id: String) : HomeChip
    /** A topic of the profile: only what speaks of it, with the search's answer for it added. */
    data class Topic(val token: String) : HomeChip

    val key: String get() = when (this) { is Filter -> "f:${filter.name}"; is Group -> "g:$id"; is Topic -> "t:$token" }

    companion object {
        fun of(key: String): HomeChip =
            if (key.startsWith("t:")) Topic(key.removePrefix("t:")) else if (key.startsWith("g:")) Group(key.removePrefix("g:")) else Filter(FeedFilter.entries.firstOrNull { "f:${it.name}" == key } ?: FeedFilter.All)
    }
}

/** What Home shows: the engine's sections, and the videos they point to. */
class HomeFeed(
    val sections: List<Section>, val items: Map<String, VideoItem>, val shorts: List<String> = emptyList(),
    /** How many subscription videos and recommendations it was built from. */
    val inputs: Pair<Int, Int> = 0 to 0,
) {
    /** The reason code of each video on screen. */
    val reasons: Map<String, String> = sections.flatMap { s -> s.items.map { it.videoId to it.reason } }.toMap()
    val channelOf: Map<String, String> = sections.flatMap { s -> s.items.map { it.videoId to it.channelId } }.toMap()
}

/**
 * The Home sections for a chip: the subscriptions and the recommendations through the engine's Home assembly, the same
 * the TV's Home calls. A filter chip narrows the videos before the engine ranks them; a group chip limits them to its
 * channels. The Live chip lists every live video, the Shorts chip the Shorts, which the engine otherwise drops.
 */
fun homeFeed(
    videos: List<FeedVideo>,
    home: HomeSignals,
    profile: it.micheledg.materialious.feed.Profile,
    chip: HomeChip,
    nowSeconds: Long,
    items: Map<String, VideoItem> = emptyMap(),
    /** The search's answer for a topic chip. */
    topicVideos: List<VideoItem> = emptyList(),
    /** The channels the viewer follows; the authors of the subscription feed count too. */
    followed: Set<String> = emptySet(),
    /** videoId to times its card was shown on this device. */
    seen: Map<String, Int> = emptyMap(),
): HomeFeed {
    val filter = (chip as? HomeChip.Filter)?.filter ?: FeedFilter.All
    val groupId = (chip as? HomeChip.Group)?.id
    val topic = (chip as? HomeChip.Topic)?.token
    val subscribed = followed + videos.map { it.authorId }.filter { it.isNotEmpty() }
    // The Live and Shorts chips list what the engine drops, so what they list is not marked as such.
    fun neutral(i: HomeItem): HomeItem = when (filter) {
        FeedFilter.Live -> i.copy(type = "video", liveNow = false, isUpcoming = false)
        FeedFilter.Shorts -> i.copy(type = "video", lengthSeconds = 0, short = false)
        else -> i
    }
    val subs = videos.filter { filter.accepts(it, nowSeconds) }.map {
        neutral(HomeItem(it.videoId, it.title, it.authorId, if (it.liveNow) "video" else it.type, it.lengthSeconds, it.published, it.liveNow, it.isUpcoming, it.viewCount, it.isShort, it.publishedText))
    }
    // Outside the subscriptions a topic's words alone find other subjects: "grand prix" is also a film of 1966.
    val companion = topic?.let { t -> Chips.companion(t, home.historyItems.values.map { it.title to it.author } + videos.map { it.title to it.author }) }
    fun fits(v: VideoItem) = companion == null || Chips.carries(v.title, v.author, companion)
    val recs = (home.recommendations.filter { filter.accepts(it.item.toFeedVideo(), nowSeconds) && fits(it.item) }).map { HomeRecommendation(neutral(it.item.toHomeItem()), it.source, it.seedVideoId, it.seedCount) }
    val extra = if (topic == null) emptyList() else topicVideos.filter(::fits).map { HomeRecommendation(neutral(it.toHomeItem()), Source.Trending) }
    val result = Home.assemble(
        feed = subs, recommendations = recs, history = home.history,
        profile = profile, now = nowSeconds * 1000, extra = extra, groupId = groupId, topic = topic, subscribed = subscribed, seen = seen,
    )
    if (BuildConfig.DEBUG) logFeed(subs, recs + extra, result.sections, profile, nowSeconds * 1000, home, subscribed)
    // The Shorts shelf: the latest clips of the first subscriptions' channels; the engine itself never lists a Short.
    val shortIds = if (filter != FeedFilter.All || groupId != null || topic != null) emptyList() else
        home.shorts.filter { (home.progress[it.videoId] ?: 0.0) < 0.9 && !Profiles.isHidden(profile, HiddenKind.Videos, it.videoId) && !Profiles.isHidden(profile, HiddenKind.Channels, it.authorId) && Profiles.priorityOf(profile, it.authorId) != Priority.Never }
            .map { it.videoId }.distinct()
    return HomeFeed(result.sections, items, shortIds, videos.size to home.recommendations.size)
}

/** One line under the log tag `HomeFeed`: candidates in, kept on screen, dropped and why. Counts only; debug builds only, as it filters again. */
private fun logFeed(subs: List<HomeItem>, recs: List<HomeRecommendation>, sections: List<Section>, profile: it.micheledg.materialious.feed.Profile, now: Long, home: HomeSignals, subscribed: Set<String>) {
    val candidates = subs.mapNotNull { Home.toCandidate(it, Source.Subscription) } + recs.mapNotNull { Home.toCandidate(it.item, it.source, it.seedVideoId) }
    val drops = HashMap<Source, HashMap<String, Int>>()
    Ranker.filter(candidates, profile, home.progress, null, now, subscribed) { c, why -> drops.getOrPut(c.source) { HashMap() }.merge(why, 1, Int::plus) }
    val sourceOf = candidates.associate { it.videoId to it.source }
    val kept = HashMap<Source, Int>()
    val lists = HashMap<String, Int>()
    for (s in sections) for (i in s.items) sourceOf[i.videoId]?.let { kept.merge(it, 1, Int::plus) }
    for (s in sections) lists.merge(s::class.simpleName.orEmpty(), s.items.size, Int::plus)
    val line = Source.entries.mapNotNull { src ->
        val n = candidates.count { it.source == src }
        if (n == 0) null else "${src.wire}: in=$n kept=${kept[src] ?: 0} dropped=${drops[src].orEmpty()}"
    }.joinToString("; ")
    HomeLog.d("build: subs=${subs.size} recs=${recs.size} shorts=${home.shorts.size} | $line | sections=$lists")
}

/**
 * Keeps the first [keep] entries of [previous] where they are and lays the rest of [ranked] after them, so a list that
 * changes under the viewer's finger changes only below what is on screen.
 */
fun keepingPrefix(previous: List<String>, keep: Int, ranked: List<String>): List<String> {
    val still = ranked.toHashSet()
    val head = previous.take(keep.coerceAtLeast(0)).filter { it in still }
    val headSet = head.toHashSet()
    return head + ranked.filterNot { it in headSet }
}

/** Home fetches more of the subscriptions until For you holds this many items, up to [FILL_PAGES_MAX] extra pages. */
private const val FILL_TARGET = 40
private const val FILL_PAGES_MAX = 3

/**
 * Home, the engine's feed: Continue watching, then the For you list with the shelves laid between its rows (what you
 * watched, a channel that floods, new things), and a row of chips for the filters and the groups. What is on screen
 * keeps its place when new videos arrive; only what is below it moves.
 */
@Composable
fun HomeTab(
    settings: SyncedSettings,
    serverUrl: String,
    feed: FeedState,
    home: HomeSignals,
    actions: ShellActions,
    grid: LazyGridState = rememberLazyGridState(),
    /** Epoch seconds the freshness is measured from; null reads the clock when the inputs change. */
    nowSeconds: Long? = null,
) {
    val instance = settings.feedInstance ?: serverUrl
    val engine = actions.home
    var chipKey by rememberSaveable { mutableStateOf(HomeChip.Filter(FeedFilter.All).key) }
    val groups = remember(engine.profile.prefs.groups) { Profiles.activeGroups(engine.profile) }
    val shownTopics = remember { arrayOf(emptyList<String>()) }
    val topics = remember(engine.profile.topics, engine.epoch, nowSeconds) {
        Chips.steady(shownTopics[0], HomeTopics.top(engine.profile, nowSeconds?.times(1000) ?: System.currentTimeMillis())).also { shownTopics[0] = it }
    }
    val chip = HomeChip.of(chipKey).let { c ->
        if ((c is HomeChip.Group && groups.none { it.id == c.id }) || (c is HomeChip.Topic && c.token !in topics)) HomeChip.Filter(FeedFilter.All) else c
    }
    // Null while the search for a topic runs.
    val foundForTopic by produceState<List<VideoItem>?>(null, chip, engine.onTopic) {
        value = null
        value = if (chip is HomeChip.Topic) engine.onTopic?.invoke(chip.token).orEmpty() else emptyList()
    }
    val topicVideos = foundForTopic.orEmpty()
    val items = remember(feed.videos, home, settings.displayThumbnailAvatars, foundForTopic) {
        val byId = LinkedHashMap<String, VideoItem>()
        home.historyItems.forEach { (id, v) -> byId[id] = v }
        home.recommendations.forEach { byId[it.item.videoId] = it.item }
        home.shorts.forEach { byId[it.videoId] = it }
        topicVideos.forEach { byId[it.videoId] = it }
        feed.videos.forEach { byId[it.videoId] = it.toItem(settings.displayThumbnailAvatars) }
        byId
    }
    // Ranking runs off the screen's thread; until the first answer the feed shows its skeleton.
    val ranked = it.micheledg.materialious.ui.rememberRanked(feed.videos, home, chip, engine.profile.prefs, engine.epoch, nowSeconds, foundForTopic, engine.channels, slot = engine.ranking) {
        chip to homeFeed(feed.videos, home, engine.profile, chip, nowSeconds ?: (System.currentTimeMillis() / 1000), items, topicVideos, engine.channels.orEmpty().mapTo(HashSet()) { it.authorId }, engine.seen())
    }
    // The answer kept on screen may be another chip's: that one is not shown under this chip.
    val matching = ranked?.takeIf { it.first == chip }?.second
    val built = matching ?: remember { HomeFeed(emptyList(), emptyMap()) }
    val ownOrder = remember { ShownOrder() }
    val shown = (engine.order ?: ownOrder).also { if (it.chip != chip) { it.chip = chip; it.ids = emptyList() } }
    val sections = remember(built) {
        // Read without subscribing: the scroll position decides how much of the old order stays, it must not re-run this.
        val keep = Snapshot.withoutReadObservation {
            val info = grid.layoutInfo
            if (grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0) 0
            // Back from another screen, scrolled, and not laid out yet: all of the order it was left in stays.
            else info.visibleItemsInfo.lastOrNull()?.let { it.index + 1 } ?: shown.ids.size
        }
        val lists = built.sections.filter { it is Section.ForYou || it is Section.Group }
        val head = lists.firstOrNull()
        if (head == null) built.sections else {
            val ids = keepingPrefix(shown.ids, keep, head.items.map { it.videoId })
            shown.ids = ids
            val byId = head.items.associateBy { it.videoId }
            val ordered = ids.mapNotNull { byId[it] }
            built.sections.map { s ->
                if (s !== head) s else when (s) {
                    is Section.ForYou -> s.copy(items = ordered)
                    is Section.Group -> s.copy(items = ordered)
                    else -> s
                }
            }
        }
    }
    fun model(id: String, progress: Float = 0f): VideoCardModel? = items[id]?.let { VideoCardModel.from(it, instance).copy(progress = progress) }
    val forYou = sections.firstOrNull { it is Section.ForYou || it is Section.Group }?.items.orEmpty().mapNotNull { model(it.videoId) }
    val shortCards = remember(built, items, settings.hideShorts) { if (settings.hideShorts) emptyList() else built.shorts.mapNotNull { model(it) } }
    val cards = remember(sections, items) {
        sections.flatMap { s -> s.items.mapNotNull { model(it.videoId) } }
    }

    // What the viewer can do with a card; the reasons stay in `built` so the menu can word them.
    var whyId by rememberSaveable { mutableStateOf<String?>(null) }
    val notInterested = stringResource(R.string.home_not_interested)
    val dontRecommend = stringResource(R.string.home_dont_recommend_channel)
    val why = stringResource(R.string.home_why)
    val more = stringResource(R.string.home_show_more)
    val less = stringResource(R.string.home_show_less)
    val menu = remember(actions, notInterested, dontRecommend, why, more, less) {
        listOfNotNull(
            actions.onNotInterested?.let { f -> VideoMenuEntry(notInterested, Icons.Filled.VisibilityOff) { f(it) } },
            actions.onDontRecommendChannel?.let { f -> VideoMenuEntry(dontRecommend, Icons.Filled.Block) { f(it) } },
            VideoMenuEntry(why, Icons.Filled.Info) { whyId = it.videoId },
            actions.onShowMore?.let { f -> VideoMenuEntry(more, Icons.Filled.Add) { f(it) } },
            actions.onShowLess?.let { f -> VideoMenuEntry(less, Icons.Filled.Remove) { f(it) } },
        )
    }
    val videoActions = remember(actions, menu, built) {
        actions.video.withExtras(menu).withOpen { id ->
            built.channelOf[id]?.let(engine.onCardOpened)
            actions.onOpenVideo(id)
        }
    }
    // The clips of the shelf play one after the other in the Shorts viewer.
    val shortActions = remember(videoActions, shortCards) {
        videoActions.withOpen { id ->
            shortCards.firstOrNull { it.videoId == id }?.channelId?.let(engine.onCardOpened)
            actions.onOpenShorts(ShortsList.Fixed(shortCards), id)
        }
    }

    ImpressionEffect(grid, built, engine)

    var editing by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    val choices = remember(engine.channels) { engine.channelChoices() }
    val chips = FeedFilter.entries.filter { (!settings.hideShorts || it != FeedFilter.Shorts) && !it.needsProgress }

    // A narrow chip would page through the whole feed to fill the screen; it stops at [FEED_NARROW_MAX] loaded videos.
    val loadFeed = { if (chip == HomeChip.Filter(FeedFilter.All) || feed.videos.size < FEED_NARROW_MAX) actions.onLoadMore() }
    val loadMore = { loadFeed(); actions.onLoadMoreHome() }
    // A page of the feed can be one channel's uploads, which the engine folds into one shelf: the list is then no
    // longer than before and the scroll never reaches its end to ask for more. Home asks by itself until it is full.
    var filled by remember(chip, feed.refreshing) { mutableStateOf(0) }
    val latestLoadMore by rememberUpdatedState(loadMore)
    // A list still being ranked says nothing about how full Home is: asking then would fetch pages on every visit.
    val current = matching != null && built.inputs == (feed.videos.size to home.recommendations.size)
    LaunchedEffect(current, chip, feed.videos.size, feed.loading, feed.refreshing, feed.endReached, feed.error, forYou.size, home.recommendations.size) {
        if (!current) return@LaunchedEffect
        if (feed.videos.isEmpty() || feed.loading || feed.refreshing || feed.error != null || forYou.size >= FILL_TARGET) return@LaunchedEffect
        if (feed.endReached && home.recommendations.isEmpty()) return@LaunchedEffect
        if (filled >= FILL_PAGES_MAX) return@LaunchedEffect
        filled++
        HomeLog.d("fill: page $filled, forYou=${forYou.size} videos=${feed.videos.size} end=${feed.endReached}")
        latestLoadMore()
    }
    FeedContent(
        feed, cards, actions.onRefresh, { loadFeed() },
        videoActions, grid = grid, onRetry = actions.onRetryFeed, onNearEnd = actions.onLoadMoreHome,
        filter = (chip as? HomeChip.Filter)?.filter ?: FeedFilter.All,
        filters = if (feed.videos.isEmpty()) emptyList() else chips, onFilter = { chipKey = HomeChip.Filter(it).key },
        chipRow = if (feed.videos.isEmpty()) null else { edge ->
            ChipRow(chips, topics, groups.map { FeedGroup(it.id, it.name, it.channelIds) }, chip, edge, engine.onSaveGroup != null,
                onSelect = { chipKey = it.key }, onEdit = { editing = it }, onNew = { creating = true })
        },
        body = { edge -> homeBody(sections, shortCards, ::model, home, videoActions, shortActions, edge) },
        // An answer from before the videos arrived is not an empty Home yet.
        preparing = !current || (chip is HomeChip.Topic && foundForTopic == null),
        filtered = chip != HomeChip.Filter(FeedFilter.All),
        onSearch = actions.onOpenSearch,
    )

    whyId?.let { id ->
        val reason = built.reasons[id] ?: "explore"
        WhySheet(items[id]?.title.orEmpty(), reason, { home.titles[it] }, onDismiss = { whyId = null })
    }
    if (creating) {
        GroupEditor(null, choices, onDismiss = { creating = false }, onSave = { name, ids -> creating = false; engine.onSaveGroup?.invoke(null, name, ids) }, onDelete = null,
            failed = engine.channelsFailed, onRetry = engine.onRetryChannels)
    }
    editing?.let { id ->
        val g = groups.firstOrNull { it.id == id }
        if (g == null) editing = null else GroupEditor(
            FeedGroup(g.id, g.name, g.channelIds), choices, onDismiss = { editing = null },
            onSave = { name, ids -> editing = null; engine.onSaveGroup?.invoke(id, name, ids) },
            onDelete = engine.onDeleteGroup?.let { del -> { editing = null; chipKey = HomeChip.Filter(FeedFilter.All).key; del(id) } },
            failed = engine.channelsFailed, onRetry = engine.onRetryChannels,
        )
    }
}

@Composable
private fun ChipRow(
    filters: List<FeedFilter>, topics: List<String>, groups: List<FeedGroup>, selected: HomeChip, edge: Boolean, canGroup: Boolean,
    onSelect: (HomeChip) -> Unit, onEdit: (String) -> Unit, onNew: () -> Unit,
) {
    LazyRow(Modifier.testTag("home-chips"), contentPadding = PaddingValues(horizontal = if (edge) 16.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // All first, then what the profile says the viewer watches, then the groups, then the other filters.
        rowItems(filters.filter { it == FeedFilter.All }) { f ->
            val c = HomeChip.Filter(f)
            FilterChip(selected = c == selected, onClick = { onSelect(c) }, label = { Text(stringResource(f.label), maxLines = 1) })
        }
        rowItems(topics, key = { "t:$it" }) { t ->
            val c = HomeChip.Topic(t)
            FilterChip(selected = c == selected, onClick = { onSelect(c) }, label = { Text(HomeTopics.title(t), maxLines = 1) }, modifier = Modifier.testTag("chip-topic-$t"))
        }
        rowItems(groups, key = { "g:${it.id}" }) { g ->
            val c = HomeChip.Group(g.id)
            // Tapping the open group again edits it.
            FilterChip(selected = c == selected, onClick = { if (c == selected) onEdit(g.id) else onSelect(c) }, label = { Text(g.name, maxLines = 1) }, modifier = Modifier.testTag("chip-group-${g.id}"))
        }
        rowItems(filters.filter { it != FeedFilter.All }) { f ->
            val c = HomeChip.Filter(f)
            FilterChip(selected = c == selected, onClick = { onSelect(c) }, label = { Text(stringResource(f.label), maxLines = 1) })
        }
        if (canGroup) item(key = "new") {
            val label = stringResource(R.string.home_group_new)
            AssistChip(
                onClick = onNew, label = { Icon(Icons.Filled.Add, contentDescription = null) },
                modifier = Modifier.testTag("chip-group-new").semantics { contentDescription = label },
            )
        }
    }
}

/**
 * The grid items in the engine's page order ([Home.layout], the same blocks the web's new UI draws): Continue watching,
 * the head of For you, the shelves, the next items, the Shorts shelf, the rest.
 */
private fun LazyGridScope.homeBody(
    sections: List<Section>, shorts: List<VideoCardModel>, model: (String, Float) -> VideoCardModel?,
    home: HomeSignals, actions: VideoActions, shortActions: VideoActions, edge: Boolean,
) {
    val full: LazyGridScope.(String, @Composable () -> Unit) -> Unit = { key, content -> item(span = { GridItemSpan(maxLineSpan) }, key = key, contentType = "shelf") { content() } }
    Home.layout(sections, shorts = shorts.isNotEmpty()).forEachIndexed { at, block ->
        when (block) {
            is HomeBlock.Grid -> {
                val cards = block.items.mapNotNull { model(it.videoId, 0f) }
                items(cards, key = { it.videoId }, contentType = { "video" }) { VideoCard(it, actions, edgeToEdge = edge) }
            }
            HomeBlock.Shorts -> full("shelf-shorts") {
                Shelf(stringResource(R.string.filter_shorts), shorts, edge, gap = 8.dp) { ShortCard(it, shortActions, Modifier.width(SHORT_SHELF_WIDTH).clip(MaterialTheme.shapes.medium), titled = true) }
            }
            is HomeBlock.Shelf -> {
                val s = block.section
                val cards = block.items.mapNotNull { model(it.videoId, if (s is Section.Continue) (home.progress[it.videoId] ?: 0.0).toFloat() else 0f) }
                if (s is Section.Continue) {
                    if (cards.isNotEmpty()) full("shelf-continue") { VideoShelf(stringResource(R.string.home_continue), cards, actions, edge) }
                } else if (cards.size >= 2 || (s is Section.Explore && cards.isNotEmpty())) full("shelf-$at") {
                    val title = when (s) {
                        is Section.Because -> stringResource(R.string.home_because, s.seedTitle)
                        is Section.Digest -> pluralStringResource(R.plurals.home_digest, s.items.size, cards.first().channel, s.items.size)
                        else -> stringResource(R.string.home_explore)
                    }
                    VideoShelf(title, cards, actions, edge)
                }
            }
        }
    }
}

/** Two Shorts and a part of the third fit a phone, so the row is seen to go on. */
private val SHORT_SHELF_WIDTH = 160.dp

@Composable
private fun VideoShelf(title: String, cards: List<VideoCardModel>, actions: VideoActions, edge: Boolean) =
    Shelf(title, cards, edge) { VideoCard(it, actions, modifier = Modifier.width(280.dp)) }

@Composable
private fun Shelf(title: String, cards: List<VideoCardModel>, edge: Boolean, gap: androidx.compose.ui.unit.Dp = 12.dp, card: @Composable (VideoCardModel) -> Unit) {
    val side = if (edge) 16.dp else 0.dp
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, modifier = Modifier.padding(start = side, end = side, bottom = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = side), horizontalArrangement = Arrangement.spacedBy(gap)) {
            rowItems(cards, key = { it.videoId }, contentType = { "video" }) { card(it) }
        }
    }
}

/** Counts a card as seen once it has been at least half on screen for a second (the engine's rule), once per session. */
@Composable
private fun ImpressionEffect(grid: LazyGridState, built: HomeFeed, engine: HomeActions) {
    val report = engine.onImpression ?: return
    val channelOf by rememberUpdatedState(built.channelOf)
    val latest by rememberUpdatedState(report)
    val tracker = remember { it.micheledg.materialious.feed.ImpressionTracker() }
    LaunchedEffect(grid) {
        while (true) {
            val info = grid.layoutInfo
            val now = System.currentTimeMillis()
            for (item in info.visibleItemsInfo) {
                val id = item.key as? String ?: continue
                val channel = channelOf[id] ?: continue
                val top = item.offset.y
                val height = item.size.height.coerceAtLeast(1)
                val visible = (minOf(info.viewportEndOffset, top + height) - maxOf(info.viewportStartOffset, top)).coerceAtLeast(0)
                if (tracker.report(id, visible.toDouble() / height, now)) latest(id, channel)
            }
            delay(250)
        }
    }
}

/** The order on screen for a chip, kept between rankings and, held above Home, while another screen covers it. */
class ShownOrder {
    internal var chip: HomeChip? = null
    internal var ids: List<String> = emptyList()
}
