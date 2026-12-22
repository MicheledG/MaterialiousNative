package it.micheledg.materialious.ui.shots

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.ComposeTestRule

/**
 * What TalkBack needs of every control on screen: a name (text or description, own or merged from children) and a
 * touch target of at least 48dp each way. Returns the problems found, empty when the screen is fine.
 */
fun ComposeTestRule.a11yProblems(minDp: Float = 48f): List<String> {
    val problems = ArrayList<String>()
    val nodes = onAllNodes(hasClickAction()).fetchSemanticsNodes()
    val density = nodes.firstOrNull()?.layoutInfo?.density?.density ?: return emptyList()
    for (n in nodes) {
        val c = n.config
        val name = (c.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty() + c.getOrNull(SemanticsProperties.ContentDescription)?.joinToString().orEmpty()).trim()
        val tag = c.getOrNull(SemanticsProperties.TestTag) ?: "?"
        val hasClick = c.getOrNull(SemanticsActions.OnClick) != null
        if (hasClick && name.isEmpty() && n.children.none { it.config.getOrNull(SemanticsProperties.Text) != null || it.config.getOrNull(SemanticsProperties.ContentDescription) != null }) {
            problems += "no name: tag=$tag at ${n.boundsInRoot}"
        }
        if (n.size.width == 0 || n.size.height == 0 || n.touchBoundsInRoot.isEmpty) continue
        // A card scrolled partly off screen has clipped bounds; what counts is the size it was laid out with.
        val w = maxOf(n.touchBoundsInRoot.width, if (n.boundsInRoot.width < n.size.width - 1) n.size.width.toFloat() else 0f) / density
        val h = maxOf(n.touchBoundsInRoot.height, if (n.boundsInRoot.height < n.size.height - 1) n.size.height.toFloat() else 0f) / density
        // Rows and cards are wider than a finger; only a control narrower or lower than the minimum is a problem.
        if (h < minDp - 0.5f || w < minDp - 0.5f) problems += "small ${w.toInt()}x${h.toInt()}dp: '$name' tag=$tag"
    }
    return problems
}

/** Fails with the list when any clickable on screen has no name or is under 48dp. */
fun ComposeTestRule.assertAccessible() {
    val p = a11yProblems()
    if (p.isNotEmpty()) throw AssertionError("Accessibility problems:\n" + p.joinToString("\n"))
}

