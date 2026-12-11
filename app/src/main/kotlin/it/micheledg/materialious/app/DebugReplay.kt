package it.micheledg.materialious.app

import android.util.Log
import it.micheledg.materialious.player.PlayerEnvironment
import it.micheledg.materialious.player.playback.ReplayedPlayer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File

/**
 * Debug builds keep the answer of one live `/player` load in the app's files and replay it, so a test
 * run spends no video load. Only called when `BuildConfig.DEBUG`.
 */
fun debugReplay(env: PlayerEnvironment, files: File) = PlayerEnvironment(
    backend = env.backend,
    captionRules = env.captionRules,
    formatPreferences = env.formatPreferences,
    autoMaxHeight = env.autoMaxHeight,
    chapters = env.chapters,
    fallback = env.fallback,
    onProgress = env.onProgress,
    prefs = env.prefs,
    plainFirst = env.plainFirst,
    onEnded = env.onEnded,
    artwork = env.artwork,
    storyboards = env.storyboards,
    replay = { id ->
        val f = File(files, "player-$id.json")
        if (!f.exists()) null else {
            val o = Json.parseToJsonElement(f.readText()).jsonObject
            fun str(k: String) = o[k]?.jsonPrimitive?.contentOrNull
            Log.i("MatApp", "replaying a saved player response (no video load)")
            ReplayedPlayer(str("response")!!, str("clientVersion")!!, str("visitorData")!!, str("osName"), str("osVersion"), str("playerId")!!)
        }
    },
    saveReplay = { id, r ->
        File(files, "player-$id.json").writeText(
            buildJsonObject {
                put("response", r.responseText); put("clientVersion", r.clientVersion); put("visitorData", r.visitorData)
                r.osName?.let { put("osName", it) }; r.osVersion?.let { put("osVersion", it) }; put("playerId", r.playerId)
            }.toString(),
        )
    },
    recordFixture = { name, content -> File(files, name).writeText(content) },
    log = { Log.i("MatApp", it) },
)
