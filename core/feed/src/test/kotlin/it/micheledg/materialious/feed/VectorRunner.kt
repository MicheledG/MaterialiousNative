package it.micheledg.materialious.feed

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** Runs one golden vector input through the engine and returns the JSON the TypeScript engine produces. */
object VectorRunner {
    private fun JsonElement.o() = this as JsonObject
    private fun JsonElement.a() = this as JsonArray
    private fun JsonElement.s() = (this as JsonPrimitive).content
    private fun JsonElement.d() = (this as JsonPrimitive).doubleOrNull ?: error("not a number: $this")
    private fun JsonElement.l() = (this as JsonPrimitive).let { it.longOrNull ?: it.doubleOrNull!!.toLong() }
    private fun JsonElement?.sOrNull() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
    private fun JsonElement?.lOrNull() = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

    fun candidate(e: JsonElement): Candidate {
        val o = e.o()
        return Candidate(
            videoId = o.getValue("videoId").s(), title = o.getValue("title").s(), channelId = o.getValue("channelId").s(),
            publishedMs = o["publishedMs"].lOrNull(), lengthSeconds = o["lengthSeconds"]?.l()?.toInt() ?: 0,
            isLive = (o["isLive"] as? JsonPrimitive)?.booleanOrNull ?: false, isShort = (o["isShort"] as? JsonPrimitive)?.booleanOrNull ?: false,
            source = Source.of(o.getValue("source").s()), seedVideoId = o["seedVideoId"].sOrNull(), seedCount = o["seedCount"].lOrNull()?.toInt() ?: 1,
            keywords = o["keywords"]?.a()?.map { it.s() }.orEmpty(), viewCount = o["viewCount"].lOrNull(),
        )
    }

    private fun subscribed(o: JsonObject): Set<String> = o["subscribed"]?.a()?.map { it.s() }?.toSet().orEmpty()

    private fun progress(el: JsonElement?): Map<String, Double> = el?.o()?.mapValues { it.value.d() }.orEmpty()

    private fun seen(el: JsonElement?): Map<String, Int> = el?.o()?.mapValues { it.value.l().toInt() }.orEmpty()

    private fun titles(el: JsonElement?): Map<String, String> = el?.o()?.mapValues { it.value.s() }.orEmpty()

    fun options(o: JsonObject) = RankOptions(
        now = o.getValue("now").l(), limit = o["limit"]?.l()?.toInt() ?: FeedConstants.DEFAULT_LIMIT, groupId = o["groupId"].sOrNull(),
        progress = progress(o["progress"]), discovery = o["discovery"].lOrNull()?.toInt(), subscribed = subscribed(o),
        seen = seen(o["seen"]), titles = titles(o["titles"]), asked = (o["asked"] as? JsonPrimitive)?.booleanOrNull ?: false,
    )

    private fun item(i: RankedItem) = JsonObject(mapOf(
        "videoId" to JsonPrimitive(i.videoId), "channelId" to JsonPrimitive(i.channelId), "score" to JsonPrimitive(i.score),
        "reason" to JsonPrimitive(i.reason), "pool" to JsonPrimitive(i.pool.wire),
    ))

    private fun shelf(i: ShelfItem) = JsonObject(mapOf(
        "videoId" to JsonPrimitive(i.videoId), "channelId" to JsonPrimitive(i.channelId), "reason" to JsonPrimitive(i.reason), "score" to JsonPrimitive(i.score),
    ))

    private fun section(s: Section): JsonElement {
        val m = LinkedHashMap<String, JsonElement>()
        m["items"] = JsonArray(s.items.map(::shelf))
        when (s) {
            is Section.Continue -> m["kind"] = JsonPrimitive("continue")
            is Section.ForYou -> m["kind"] = JsonPrimitive("forYou")
            is Section.Explore -> m["kind"] = JsonPrimitive("explore")
            is Section.Group -> { m["kind"] = JsonPrimitive("group"); m["groupId"] = JsonPrimitive(s.groupId) }
            is Section.Digest -> { m["kind"] = JsonPrimitive("digest"); m["channelId"] = JsonPrimitive(s.channelId) }
            is Section.Because -> {
                m["kind"] = JsonPrimitive("because")
                m["seed"] = JsonObject(mapOf("videoId" to JsonPrimitive(s.seedVideoId), "title" to JsonPrimitive(s.seedTitle)))
            }
        }
        return JsonObject(m)
    }

    private fun ctx(o: JsonObject) = FeedContext(
        topic = o["topic"].sOrNull(),
        now = o.getValue("now").l(), limit = o["limit"]?.l()?.toInt() ?: FeedConstants.DEFAULT_LIMIT, groupId = o["groupId"].sOrNull(),
        progress = progress(o["progress"]), discovery = o["discovery"].lOrNull()?.toInt(),
        partial = o["partial"]?.a()?.map { p -> p.o().let { PartialWatch(it.getValue("videoId").s(), it.getValue("title").s(), it.getValue("channelId").s(), it.getValue("progress").d(), it.getValue("watchedSeconds").d(), it.getValue("remainingSeconds").d(), it.getValue("at").l()) } }.orEmpty(),
        recentWatches = o["recentWatches"]?.a()?.map { p -> p.o().let { RecentWatch(it.getValue("videoId").s(), it.getValue("title").s(), it.getValue("channelId").s(), it.getValue("at").l(), it.getValue("completion").d()) } }.orEmpty(),
        subscribed = subscribed(o), seen = seen(o["seen"]), titles = titles(o["titles"]),
    )

    private fun homeItem(e: JsonElement): HomeItem {
        val o = e.o()
        return HomeItem(
            videoId = o["videoId"].sOrNull().orEmpty(), title = o["title"].sOrNull().orEmpty(), authorId = o["authorId"].sOrNull().orEmpty(),
            type = o["type"].sOrNull() ?: "video", lengthSeconds = o["lengthSeconds"].lOrNull()?.toInt() ?: 0, published = o["published"].lOrNull() ?: 0,
            liveNow = (o["liveNow"] as? JsonPrimitive)?.booleanOrNull ?: false, isUpcoming = (o["isUpcoming"] as? JsonPrimitive)?.booleanOrNull ?: false,
            short = (o["short"] as? JsonPrimitive)?.booleanOrNull ?: false, viewCount = o["viewCount"].lOrNull(),
            publishedText = o["publishedText"].sOrNull().orEmpty(),
        )
    }

    private fun recommendation(e: JsonElement): HomeRecommendation {
        val o = e.o()
        return HomeRecommendation(homeItem(o.getValue("item")), Source.of(o.getValue("source").s()), o["seedVideoId"].sOrNull(), o["seedCount"].lOrNull()?.toInt() ?: 1)
    }

    private fun historyEntry(e: JsonElement): HomeHistoryEntry {
        val o = e.o()
        return HomeHistoryEntry(
            o.getValue("videoId").s(), o.getValue("title").s(), o["authorId"].sOrNull(), o.getValue("lengthSeconds").l().toInt(),
            o.getValue("progressSeconds").d(), o.getValue("watchedMs").l(),
        )
    }

    private fun ids(items: List<ShelfItem>) = JsonArray(items.map { JsonPrimitive(it.videoId) })

    private fun sectionName(s: Section) = when (s) {
        is Section.Continue -> "continue"; is Section.ForYou -> "forYou"; is Section.Group -> "group"
        is Section.Because -> "because"; is Section.Digest -> "digest"; is Section.Explore -> "explore"
    }

    private fun block(b: HomeBlock): JsonElement = when (b) {
        HomeBlock.Shorts -> JsonObject(mapOf("kind" to JsonPrimitive("shorts")))
        is HomeBlock.Grid -> JsonObject(mapOf("kind" to JsonPrimitive("grid"), "ids" to ids(b.items)))
        is HomeBlock.Shelf -> JsonObject(mapOf("kind" to JsonPrimitive("shelf"), "section" to JsonPrimitive(sectionName(b.section)), "ids" to ids(b.items)))
    }

    private fun row(r: TvRow): JsonElement {
        fun o(kind: String, items: List<ShelfItem>, vararg more: Pair<String, JsonElement>) =
            JsonObject(mapOf("kind" to JsonPrimitive(kind), "ids" to ids(items)) + more)
        return when (r) {
            TvRow.Shorts -> JsonObject(mapOf("kind" to JsonPrimitive("shorts")))
            is TvRow.ForYou -> o("forYou", r.items)
            is TvRow.Continue -> o("continue", r.items)
            is TvRow.Because -> o("because", r.items, "seed" to JsonPrimitive(r.seedVideoId))
            is TvRow.Digest -> o("digest", r.items, "channelId" to JsonPrimitive(r.channelId))
            is TvRow.Explore -> o("explore", r.items)
            is TvRow.Topic -> o("topic", r.items)
        }
    }

    private fun profileOf(el: JsonElement?): Profile = el?.let(ProfileJson::parseProfile) ?: Profile.EMPTY

    fun run(case: JsonObject): JsonElement {
        val input = case.getValue("input").o()
        return when (val kind = case.getValue("kind").s()) {
            "rank" -> JsonObject(mapOf("items" to JsonArray(
                Ranker.rank(input.getValue("candidates").a().map(::candidate), profileOf(input["profile"]), options(input.getValue("options").o())).map(::item),
            )))
            "channelOrder" -> JsonObject(mapOf("ids" to JsonArray(
                Ranker.orderChannels(
                    input.getValue("channels").a().map { e -> e.o().let { OrderChannel(it.getValue("id").s(), it.getValue("name").s(), it["latestMs"].lOrNull(), (it.getValue("unseen") as JsonPrimitive).booleanOrNull ?: false) } },
                    profileOf(input["profile"]), input.getValue("now").l(), ChannelOrderMode.of(input.getValue("mode").s()),
                ).map { JsonPrimitive(it) },
            )))
            "feed" -> JsonObject(mapOf("sections" to JsonArray(
                Shelves.build(input.getValue("candidates").a().map(::candidate), profileOf(input["profile"]), ctx(input.getValue("ctx").o())).map(::section),
            )))
            "home" -> {
                val shorts = (input.getValue("shorts") as JsonPrimitive).booleanOrNull ?: false
                val result = Home.assemble(
                    feed = input.getValue("feed").a().map(::homeItem), recommendations = input.getValue("recommendations").a().map(::recommendation),
                    history = input.getValue("history").a().map(::historyEntry), profile = profileOf(input["profile"]), now = input.getValue("now").l(),
                    extra = input["extra"]?.a()?.map(::recommendation).orEmpty(), groupId = input["groupId"].sOrNull(), topic = input["topic"].sOrNull(),
                    subscribed = subscribed(input), seen = seen(input["seen"]),
                )
                JsonObject(mapOf(
                    "sections" to JsonArray(result.sections.map(::section)),
                    "titles" to JsonObject(result.titles.mapValues { JsonPrimitive(it.value) }),
                    "blocks" to JsonArray(Home.layout(result.sections, shorts = shorts).map(::block)),
                    "rows" to JsonArray(Home.tvRows(result.sections, shorts).map(::row)),
                ))
            }
            "homeSources" -> {
                val history = input.getValue("history").a().map(::historyEntry)
                val profile = profileOf(input["profile"])
                val now = input.getValue("now").l()
                val relatedBy = input.getValue("related").o().mapValues { e -> e.value.a().map(::homeItem) }
                val channelVideos = input.getValue("channelVideos").o().mapValues { e -> e.value.a().map(::homeItem) }
                val seeds = Home.relatedSeeds(history, profile, now)
                val more = Home.relatedSeeds(history, profile, now, 5, 5)
                val related = Home.interleaveRelated(seeds.map { it.videoId to relatedBy[it.videoId].orEmpty() })
                val picks = Home.pickTakeoutChannels(profile, input.getValue("subscribed").a().map { it.s() }.toSet(), now)
                val merged = Home.withTakeoutChannels(related, picks.map { channelVideos[it].orEmpty() }, input.getValue("trending").a().map(::homeItem))
                fun text(v: String?) = v?.let { JsonPrimitive(it) } ?: JsonNull
                JsonObject(mapOf(
                    "seeds" to JsonArray(seeds.map { JsonPrimitive(it.videoId) }),
                    "moreSeeds" to JsonArray(more.map { JsonPrimitive(it.videoId) }),
                    "related" to JsonArray(related.map { JsonObject(mapOf("videoId" to JsonPrimitive(it.item.videoId), "seed" to text(it.seedVideoId))) }),
                    "picks" to JsonArray(picks.map { JsonPrimitive(it) }),
                    "merged" to JsonArray(merged.map { r ->
                        JsonObject(buildMap {
                            put("videoId", JsonPrimitive(r.item.videoId)); put("source", JsonPrimitive(r.source.wire))
                            r.seedVideoId?.let { put("seed", JsonPrimitive(it)) }
                        })
                    }),
                    "shorts" to JsonArray(Home.interleaveShorts(input.getValue("shortsLists").a().map { l -> l.a().map(::homeItem) }).map { JsonPrimitive(it.videoId) }),
                ))
            }
            "chips" -> {
                val chips = Chips.topicChips(profileOf(input["profile"]), input.getValue("now").l(), input["max"]?.l()?.toInt() ?: Chips.MAX)
                JsonObject(mapOf("chips" to JsonArray(chips.map { JsonPrimitive(it) }), "labels" to JsonArray(chips.map { JsonPrimitive(Chips.label(it)) })))
            }
            "merge" -> JsonObject(mapOf("merged" to ProfileJson.profile(Profiles.merge(profileOf(input["a"]), profileOf(input["b"])))))
            "takeout" -> {
                val files = input.getValue("files").o()
                val seed = Takeout.buildSeed(TakeoutInput(files["watchHistory"].sOrNull(), files["searchHistory"].sOrNull(), files["subscriptions"].sOrNull(), files["liked"].sOrNull()), input.getValue("now").l())
                JsonObject(mapOf(
                    "profile" to ProfileJson.profile(seed.profile),
                    "subscribedChannelIds" to JsonArray(seed.subscribedChannelIds.map { JsonPrimitive(it) }),
                    "likedVideoIds" to JsonArray(seed.likedVideoIds.map { JsonPrimitive(it) }),
                    "stats" to JsonObject(mapOf(
                        "historyEntries" to JsonPrimitive(seed.stats.historyEntries), "channels" to JsonPrimitive(seed.stats.channels),
                        "subscriptions" to JsonPrimitive(seed.stats.subscriptions), "liked" to JsonPrimitive(seed.stats.liked), "searches" to JsonPrimitive(seed.stats.searches),
                    )),
                ))
            }
            "historySeed" -> {
                var p = profileOf(input["profile"])
                val applied = ArrayList<JsonElement>()
                for (run in input.getValue("runs").a()) {
                    val r = run.o()
                    val now = r.getValue("now").l()
                    val history = r.getValue("history").a().map { e ->
                        val h = e.o()
                        HistoryEntry(h.getValue("videoId").s(), h.getValue("title").s(), h.getValue("channelId").s(), h.getValue("channelName").s(), h.getValue("at").l())
                    }
                    val go = history.isNotEmpty() && Takeout.shouldSeedFromHistory(p)
                    if (go) p = Takeout.applyHistorySeed(p, Takeout.seedFromAppHistory(history, now), now)
                    applied.add(JsonPrimitive(go))
                }
                JsonObject(mapOf("applied" to JsonArray(applied), "profile" to ProfileJson.profile(p)))
            }
            "tokenize" -> {
                val bigrams = Topics.frequentBigrams(input["corpus"]?.a()?.map { it.s() }.orEmpty())
                JsonObject(mapOf("tokens" to JsonArray(input.getValue("texts").a().map { t -> JsonArray(Topics.tokenize(t.s(), bigrams).map { JsonPrimitive(it) }) })))
            }
            "signals" -> {
                var p = profileOf(input["profile"])
                for (e in input.getValue("events").a()) {
                    val o = e.o()
                    val dev = o["dev"].sOrNull().orEmpty()
                    val now = o.getValue("now").l()
                    p = when (val t = o.getValue("type").s()) {
                        "watch" -> Signals.recordWatch(p, dev, now, WatchSignal(o.getValue("channelId").s(), o.getValue("title").s(), o["keywords"]?.a()?.map { it.s() }.orEmpty(), o.getValue("watchedSeconds").d(), o.getValue("durationSeconds").d()))
                        "like" -> Signals.recordLike(p, dev, now, o.getValue("channelId").s(), o.getValue("title").s())
                        "click" -> Signals.recordClick(p, dev, now, o.getValue("channelId").s())
                        "impressions" -> Signals.recordImpressions(p, dev, now, o.getValue("channelIds").a().map { it.s() })
                        "notInterested" -> Signals.recordNotInterested(p, dev, now, o.getValue("videoId").s(), o.getValue("channelId").s(), o.getValue("title").s())
                        "dontRecommend" -> Signals.recordDontRecommend(p, now, o.getValue("channelId").s())
                        else -> error("unknown event $t")
                    }
                }
                JsonObject(mapOf("profile" to ProfileJson.profile(p)))
            }
            else -> error("unknown vector kind $kind")
        }
    }
}
