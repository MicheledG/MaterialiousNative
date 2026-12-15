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
            source = Source.of(o.getValue("source").s()), seedVideoId = o["seedVideoId"].sOrNull(),
            keywords = o["keywords"]?.a()?.map { it.s() }.orEmpty(),
        )
    }

    private fun progress(el: JsonElement?): Map<String, Double> = el?.o()?.mapValues { it.value.d() }.orEmpty()

    fun options(o: JsonObject) = RankOptions(
        now = o.getValue("now").l(), limit = o["limit"]?.l()?.toInt() ?: FeedConstants.DEFAULT_LIMIT, groupId = o["groupId"].sOrNull(),
        progress = progress(o["progress"]), discovery = o["discovery"].lOrNull()?.toInt(),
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
        partial = o["partial"]?.a()?.map { p -> p.o().let { PartialWatch(it.getValue("videoId").s(), it.getValue("title").s(), it.getValue("channelId").s(), it.getValue("progress").d(), it.getValue("at").l()) } }.orEmpty(),
        recentWatches = o["recentWatches"]?.a()?.map { p -> p.o().let { RecentWatch(it.getValue("videoId").s(), it.getValue("title").s(), it.getValue("channelId").s(), it.getValue("at").l(), it.getValue("completion").d()) } }.orEmpty(),
    )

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
                    val dev = o.getValue("dev").s()
                    val now = o.getValue("now").l()
                    p = when (val t = o.getValue("type").s()) {
                        "watch" -> Signals.recordWatch(p, dev, now, WatchSignal(o.getValue("channelId").s(), o.getValue("title").s(), o["keywords"]?.a()?.map { it.s() }.orEmpty(), o.getValue("watchedSeconds").d(), o.getValue("durationSeconds").d()))
                        "like" -> Signals.recordLike(p, dev, now, o.getValue("channelId").s(), o.getValue("title").s())
                        "click" -> Signals.recordClick(p, dev, now, o.getValue("channelId").s())
                        "impressions" -> Signals.recordImpressions(p, dev, now, o.getValue("channelIds").a().map { it.s() })
                        else -> error("unknown event $t")
                    }
                }
                JsonObject(mapOf("profile" to ProfileJson.profile(p)))
            }
            else -> error("unknown vector kind $kind")
        }
    }
}
