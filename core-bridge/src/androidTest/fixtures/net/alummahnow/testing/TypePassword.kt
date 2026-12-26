package net.alummahnow.testing

import android.os.Bundle
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry

/**
 * Types [value] into the password field on screen, without a log line about it. It fills only a field that is marked as
 * a password (its text shows as dots). False when there is no such field (yet).
 */
fun typePassword(value: String): Boolean {
    val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
    val roots = automation.windows.mapNotNull { it.root } + listOfNotNull(automation.rootInActiveWindow)
    val field = roots.firstNotNullOfOrNull(::passwordField) ?: return false
    val text = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value) }
    return field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text)
}

private fun passwordField(node: AccessibilityNodeInfo): AccessibilityNodeInfo? = if (node.isPassword) {
    node
} else {
    (0 until node.childCount).firstNotNullOfOrNull { i -> node.getChild(i)?.let(::passwordField) }
}
