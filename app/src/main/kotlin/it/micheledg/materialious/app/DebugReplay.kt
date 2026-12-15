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
    nextUp = env.nextUp,
    playsOn = env.playsOn,
    artwork = env.artwork,
    storyboards = env.storyboards,
    debugClip = { id -> debugClipItem(id, files) },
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

/**
 * Debug builds: a video id starting with "debugclip" plays `files/debug-clip.mp4` (pushed by the device test) through the real
 * player and media session, named and drawn from `files/debug-clip.jpg`. The constant check lets R8 drop all of it from release.
 */
private fun debugClipItem(id: String, files: File): androidx.media3.common.MediaItem? {
    if (!it.micheledg.materialious.BuildConfig.DEBUG || !id.startsWith("debugclip")) return null
    val clip = File(files, "debug-clip.mp4").takeIf { it.exists() } ?: return null
    val meta = androidx.media3.common.MediaMetadata.Builder().setTitle("Debug clip").setArtist("Debug channel")
    File(files, "debug-clip.jpg").takeIf { it.exists() }?.let { meta.setArtworkData(it.readBytes(), androidx.media3.common.MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
    return androidx.media3.common.MediaItem.Builder().setUri(android.net.Uri.fromFile(clip)).setMediaMetadata(meta.build()).build()
}
