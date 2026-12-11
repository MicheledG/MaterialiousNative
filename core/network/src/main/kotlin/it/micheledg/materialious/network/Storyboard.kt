package it.micheledg.materialious.network

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * One level of a video's storyboard: sprite sheets of small frames, one frame every [intervalMs].
 * [templateUrl] has `$M` where the sheet number goes; a sheet is [columns] x [rows] tiles of [width] x [height] pixels.
 */
data class Storyboard(
    val templateUrl: String,
    val width: Int,
    val height: Int,
    val count: Int,
    val intervalMs: Long,
    val columns: Int,
    val rows: Int,
) {
    val tilesPerSheet: Int get() = (columns * rows).coerceAtLeast(1)

    /** Where the frame for [positionMs] is: which sheet, and which pixels of it. */
    fun tileAt(positionMs: Long): StoryboardTile {
        val index = if (intervalMs <= 0 || count <= 0) 0 else (positionMs.coerceAtLeast(0) / intervalMs).toInt().coerceIn(0, count - 1)
        val inSheet = index % tilesPerSheet
        return StoryboardTile(
            sheet = index / tilesPerSheet,
            x = (inSheet % columns.coerceAtLeast(1)) * width,
            y = (inSheet / columns.coerceAtLeast(1)) * height,
            width = width,
            height = height,
        )
    }

    /** The address of sprite sheet [sheet]. */
    fun sheetUrl(sheet: Int): String = templateUrl.replace("\$M", sheet.toString())

    companion object {
        /** The width the preview bubble wants, in pixels. */
        const val WANTED_WIDTH = 160

        /**
         * The level to use: the smallest one at least [WANTED_WIDTH] wide (sharp enough for the bubble, smallest sheets),
         * otherwise the widest there is. Levels that cannot be cut (no interval, no tiles) are ignored.
         */
        fun best(levels: List<Storyboard>): Storyboard? {
            val usable = levels.filter { it.intervalMs > 0 && it.count > 0 && it.columns > 0 && it.rows > 0 && it.width > 0 && it.height > 0 && "\$M" in it.templateUrl }
            return usable.filter { it.width >= WANTED_WIDTH }.minByOrNull { it.width } ?: usable.maxByOrNull { it.width }
        }

        /** The answer of Invidious `/api/v1/storyboards/<id>`. */
        fun parse(element: JsonElement): List<Storyboard> {
            val list: JsonArray = (element as? JsonObject)?.get("storyboards")?.jsonArray ?: return emptyList()
            return list.mapNotNull { item ->
                val o = item as? JsonObject ?: return@mapNotNull null
                fun int(key: String) = o[key]?.jsonPrimitive?.intOrNull
                Storyboard(
                    templateUrl = o["templateUrl"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                    width = int("width") ?: return@mapNotNull null,
                    height = int("height") ?: return@mapNotNull null,
                    count = int("count") ?: return@mapNotNull null,
                    intervalMs = o["interval"]?.jsonPrimitive?.longOrNull ?: return@mapNotNull null,
                    columns = int("storyboardWidth") ?: return@mapNotNull null,
                    rows = int("storyboardHeight") ?: return@mapNotNull null,
                )
            }
        }
    }
}

/** A rectangle of sprite sheet number [sheet], in pixels. */
data class StoryboardTile(val sheet: Int, val x: Int, val y: Int, val width: Int, val height: Int)
