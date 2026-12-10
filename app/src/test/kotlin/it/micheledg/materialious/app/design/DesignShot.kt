package it.micheledg.materialious.app.design

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.roborazziSystemPropertyOutputDirectory
import it.micheledg.materialious.app.ui.MaterialiousTheme

/** Light, dark, and the two large-font cases the owner checks (1.3 and 2.0). */
enum class ShotVariant(val suffix: String, val dark: Boolean, val fontScale: Float) {
    Light("light", false, 1f),
    Dark("dark", true, 1f),
    Font13("font13", false, 1.3f),
    Font20("font20", false, 2f),
}

const val PHONE = "w412dp-h915dp-xhdpi"
const val TABLET = "w1100dp-h700dp-hdpi"

/**
 * One design shot: the composable on the real theme, rendered by Robolectric and written as
 * `design/shots/<area>/<name>-<device>-<variant>.png` when `:app:recordRoborazziDebug` runs.
 */
@OptIn(ExperimentalRoborazziApi::class)
fun ComposeContentTestRule.designShot(
    device: String,
    area: String,
    name: String,
    variants: List<ShotVariant> = ShotVariant.entries,
    /** The whole screen, windows included: what a menu or a dialog needs. */
    screen: Boolean = false,
    content: @Composable () -> Unit,
) {
    var variant by mutableStateOf(variants.first())
    setContent {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, variant.fontScale)) {
            MaterialiousTheme(dark = variant.dark, dynamic = false) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() }
            }
        }
    }
    for (v in variants) {
        variant = v
        waitForIdle()
        val path = "${roborazziSystemPropertyOutputDirectory()}/$area/$name-$device-${v.suffix}.png"
        if (screen) captureScreenRoboImage(path) else onRoot().captureRoboImage(path)
    }
}
