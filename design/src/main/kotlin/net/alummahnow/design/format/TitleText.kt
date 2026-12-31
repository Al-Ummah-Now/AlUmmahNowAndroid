package net.alummahnow.design.format

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import java.util.Locale
import net.alummahnow.design.R

/**
 * The message for a title over the cap, the web's `title_too_long` text: "This title is too long. A title can have up
 * to 1,000 characters in each language." / «… في كل لغة ١٠٠٠ حرف.». A limit is an exact value, never compact; the noun
 * agrees with the number through the plurals (Arabic 1000 → «حرف»).
 */
@Composable
fun titleTooLongText(max: Int): String = LocalResources.current.titleTooLongText(max, currentLocale())

/** [titleTooLongText] outside composition. */
fun Resources.titleTooLongText(max: Int, locale: Locale = displayLocale()): String {
    val characters = AunFormat.format(getQuantityString(R.plurals.aun_characters, max), locale, AunFormat.number(max.toLong(), locale))
    return AunFormat.format(getString(R.string.aun_error_title_too_long), locale, characters)
}

/**
 * A title's own direction (the web's `dir="auto"`): it reads, aligns and ellipsizes by its first strong letter, so an
 * English title in the Arabic UI ends with "…" on its right, an Arabic one in English on its left.
 */
fun TextStyle.ownDirection(): TextStyle = copy(textDirection = TextDirection.Content)

/**
 * A title beside a picture or over the channel's line: it reads and ellipsizes in its [ownDirection] and keeps to the
 * page's start (the web's `.own-dir`), so an Arabic title in the English UI is not on the far side of its card.
 */
@Composable
fun TextStyle.titleAtStart(): TextStyle =
    ownDirection().copy(textAlign = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right)
