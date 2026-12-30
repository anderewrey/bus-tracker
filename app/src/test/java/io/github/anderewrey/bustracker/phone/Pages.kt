// SPDX-FileCopyrightText: 2026 anderewrey
// SPDX-License-Identifier: GPL-3.0-or-later

package io.github.anderewrey.bustracker.phone

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo

/** The title on top of the page shown. */
internal fun ComposeTestRule.page(): String {
    waitForIdle()
    val plainText = SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) and !hasClickAction() and !hasAnyAncestor(hasClickAction())
    return onAllNodes(plainText, useUnmergedTree = true).onFirst().fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("")
}

/** The switch or box on the same line as [label]. */
internal fun ComposeTestRule.switch(label: String): SemanticsNodeInteraction {
    return switchAt(onNodeWithText(label).fetchSemanticsNode().boundsInRoot.center.y)
}

/** The switch or box at the height [y] of the screen. */
internal fun ComposeTestRule.switchAt(y: Float): SemanticsNodeInteraction =
    onNode(isToggleable() and SemanticsMatcher("at $y") { y in it.boundsInRoot.top..it.boundsInRoot.bottom })

/** Waits until the screen says [text], after an answer of the portal. */
internal fun ComposeTestRule.waitFor(phone: SchoolMorning, text: String) =
    phone.waitUntil("\"$text\" is shown") { onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

/** Taps the first thing that says [text], and gives the page shown then. */
internal fun ComposeTestRule.tap(text: String): String {
    val link = hasText(text, substring = true) and hasClickAction()
    val inAScroll = link and hasAnyAncestor(hasScrollAction())
    if (onAllNodes(inAScroll).fetchSemanticsNodes().isNotEmpty()) onAllNodes(inAScroll).onFirst().performScrollTo()
    onAllNodes(link).onFirst().performClick()
    return page()
}
