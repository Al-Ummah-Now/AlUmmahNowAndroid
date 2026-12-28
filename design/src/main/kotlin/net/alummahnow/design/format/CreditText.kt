package net.alummahnow.design.format

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import net.alummahnow.design.R

/** "and 3 more" / «و٣ قنوات أخرى»: the channels after the one that is named. */
fun Resources.creditMore(others: Int): String = aunPlural(R.plurals.aun_credit_more, others, others)

/**
 * What follows the owner's name in a credit of [names] (the owner first, two or more): "and B", or "and 3 more". Arabic
 * «و» joins an Arabic name, and takes a space before a name in another script.
 */
fun Resources.creditRest(names: List<String>): String {
    if (names.size != 2) return creditMore(names.size - 1)
    val second = names[1].trim()
    val joins = second.firstOrNull()?.let { it in ARABIC } == true
    return aunString(if (joins) R.string.aun_credit_and else R.string.aun_credit_and_spaced, AunFormat.isolate(second))
}

/** The credit as one line of plain text, for screen readers, shares and the system's player. */
fun Resources.creditText(names: List<String>): String =
    if (names.size < 2) names.firstOrNull().orEmpty() else "${AunFormat.isolate(names[0])} ${creditRest(names)}"

@Composable
fun creditMore(others: Int): String = LocalResources.current.creditMore(others)

@Composable
fun creditRest(names: List<String>): String = LocalResources.current.creditRest(names)

@Composable
fun creditText(names: List<String>): String = LocalResources.current.creditText(names)

private val ARABIC = '\u0600'..'\u06FF'
