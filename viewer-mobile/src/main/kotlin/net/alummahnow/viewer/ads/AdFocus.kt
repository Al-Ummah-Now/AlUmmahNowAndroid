package net.alummahnow.viewer.ads

import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.delay

/**
 * For TalkBack: what has the focus when the part tagged [tag] goes away. Call this while it is there and the result once
 * it is gone: the focus moves to what stands next in the same list, or else before it, and is not lost.
 */
internal fun focusAfter(view: View, tag: String): suspend () -> Unit {
    val talkBack = view.context.getSystemService(AccessibilityManager::class.java)
    val leaving = nodes(view).firstOrNull { it.config.getOrNull(SemanticsProperties.TestTag) == tag }
    if (talkBack?.isTouchExplorationEnabled != true || leaving == null) return {}
    val top = leaving.boundsInRoot.top
    val list = generateSequence(leaving.parent) { it.parent }.firstOrNull { SemanticsProperties.VerticalScrollAxisRange in it.config }?.id
    return {
        // The menu or the dialog closes first, and gives the focus back to the page's window
        delay(WINDOW_CLOSES_MS)
        nextTo(nodes(view), list, top)?.let {
            view.accessibilityNodeProvider?.performAction(it.id, AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS, null)
        }
    }
}

// The semantics of the page being drawn; the name is the library's, the interface is public
private fun nodes(
    view: View
): List<SemanticsNode> = (view as? RootForTest)?.semanticsOwner?.getAllSemanticsNodes(mergingEnabled = true).orEmpty()

private fun nextTo(nodes: List<SemanticsNode>, list: Int?, top: Float): SemanticsNode? {
    val inList = nodes.filter { node ->
        node.isSpoken() && !node.boundsInRoot.isEmpty && generateSequence(node.parent) { it.parent }.any { it.id == list }
    }
    return inList.filter { it.boundsInRoot.top >= top }.minByOrNull { it.boundsInRoot.top } ?: inList.maxByOrNull { it.boundsInRoot.top }
}

private fun SemanticsNode.isSpoken(): Boolean = SemanticsProperties.Text in config ||
    SemanticsProperties.ContentDescription in config ||
    SemanticsActions.OnClick in config

private const val WINDOW_CLOSES_MS = 300L
