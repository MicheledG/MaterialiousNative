package it.micheledg.materialious.ui.shots

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.Paint
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.test.FakeImageLoaderEngine
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import java.io.File
import org.robolectric.Shadows.shadowOf

/** The four renders every screen gets: light, dark, and the system font at 1.3x and 2.0x. */
enum class Look(val label: String, val dark: Boolean, val fontScale: Float) {
    Light("light", false, 1f), Dark("dark", true, 1f), Font13("font13", false, 1.3f), Font20("font20", false, 2f),
}

/** Serves a flat colour for every image address, so cards show a picture where the network is off. */
fun installFakeImages() {
    val colors = listOf(0xFF8FB4C9, 0xFFC9A98F, 0xFF9FC98F, 0xFFC98FB4, 0xFFB4A9D6, 0xFFD6C98F).map { it.toInt() }
    val engine = FakeImageLoaderEngine.Builder().apply {
        colors.forEachIndexed { k, c ->
            intercept({ data -> (data.hashCode().let { if (it < 0) -it else it } % colors.size) == k }, ColorImage(c))
        }
        default(ColorImage(colors[0]))
    }.build()
    val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components { add(engine) }.build())
}

/**
 * Renders [content] once per [Look] and writes `shots/<device>-<screen>-<look>.png` (Roborazzi: record with
 * `record<Module>RoborazziDebug`, compare with `verify...`), plus one contact sheet of the four looks in
 * `build/sheets/` for the eye.
 */
@OptIn(ExperimentalRoborazziApi::class)
fun ComposeContentTestRule.shootAllLooks(device: String, screen: String, windows: Boolean = false, content: @Composable () -> Unit) {
    val look = mutableStateOf(Look.Light)
    setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, look.value.fontScale)) {
            MaterialTheme(colorScheme = if (look.value.dark) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
    }
    val tiles = ArrayList<Pair<String, Bitmap>>()
    for (l in Look.entries) {
        look.value = l
        shadowOf(Looper.getMainLooper()).idle()
        waitForIdle()
        val path = "shots/$device-$screen-${l.label}.png"
        // A dialog is a window of its own: only a capture of the whole screen has it.
        if (windows) captureScreenRoboImage(path) else onRoot().captureRoboImage(path)
        // In record mode the file is there; the sheet is only for the eye.
        File(path).takeIf { it.exists() }?.let { f -> android.graphics.BitmapFactory.decodeFile(f.path)?.let { tiles += l.label to it } }
    }
    if (tiles.size == Look.entries.size) writeSheet("$device-$screen", tiles)
}

private fun writeSheet(name: String, tiles: List<Pair<String, Bitmap>>) {
    val scale = 0.4f
    val w = (tiles.first().second.width * scale).toInt()
    val h = (tiles.first().second.height * scale).toInt()
    val label = 36
    val sheet = Bitmap.createBitmap(w * tiles.size + 8 * (tiles.size - 1), h + label, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(sheet)
    canvas.drawColor(AColor.rgb(120, 120, 120))
    val paint = Paint().apply { color = AColor.WHITE; textSize = 26f }
    tiles.forEachIndexed { i, (text, bmp) ->
        val x = i * (w + 8)
        canvas.drawText(text, x + 6f, 27f, paint)
        canvas.drawBitmap(Bitmap.createScaledBitmap(bmp, w, h, true), x.toFloat(), label.toFloat(), null)
    }
    val dir = File("build/sheets").also { it.mkdirs() }
    File(dir, "$name.png").outputStream().use { sheet.compress(Bitmap.CompressFormat.PNG, 90, it) }
}
