package it.micheledg.materialious.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The names of the bottom bar are read whole on a narrow phone, also with a large system font. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-port-xxhdpi")
class NavigationLabelTest {
    @get:Rule val compose = createComposeRule()

    private fun check(fontScale: Float) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialiousTheme(dynamic = false) { TabSuite(Tab.Home, {}) {} }
            }
        }
        Tab.entries.forEach { tab ->
            val name = RuntimeEnvironment.getApplication().getString(tab.label)
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(name, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()
            assertFalse("$name overflows at $fontScale", layout.hasVisualOverflow)
            assertFalse("$name is cut at $fontScale", layout.isLineEllipsized(0))
        }
    }

    @Test fun englishAtNormalText() = check(1f)
    @Test fun englishAtLargeText() = check(1.3f)
    @Test fun englishAtDoubleText() = check(2f)
    @Test @Config(qualifiers = "+it") fun italianAtNormalText() = check(1f)
    @Test @Config(qualifiers = "+it") fun italianAtLargeText() = check(1.3f)
    @Test @Config(qualifiers = "+it") fun italianAtDoubleText() = check(2f)
}
