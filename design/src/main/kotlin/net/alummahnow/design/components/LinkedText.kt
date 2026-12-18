package net.alummahnow.design.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import net.alummahnow.design.format.TextLinks
import net.alummahnow.design.format.TextPiece
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color

/**
 * User-written text (a comment, a description) whose times seek the player ([onSeek], in seconds) and whose web
 * addresses open ([onOpenUrl]), as the website's `CommentText`. Without a handler that kind stays plain text.
 * [maxSeconds] drops times past the video's end.
 */
@Composable
fun LinkedText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    onSeek: ((Long) -> Unit)? = null,
    onOpenUrl: ((String) -> Unit)? = null,
    maxSeconds: Long? = null,
    maxLines: Int = Int.MAX_VALUE
) {
    val link = LocalFanous.current.colors.link.color
    val annotated = remember(text, onSeek != null, onOpenUrl != null, maxSeconds, link) {
        linkedString(text, link, onSeek, onOpenUrl, maxSeconds)
    }
    Text(annotated, modifier = modifier, style = style, color = color, maxLines = maxLines)
}

/** [text] with its times and links as [LinkAnnotation]s; exposed for tests. */
fun linkedString(
    text: String,
    linkColor: Color,
    onSeek: ((Long) -> Unit)?,
    onOpenUrl: ((String) -> Unit)?,
    maxSeconds: Long? = null
): AnnotatedString {
    val styles = TextLinkStyles(SpanStyle(color = linkColor, fontWeight = FontWeight.Medium))
    val pieces = TextLinks.split(text, maxSeconds, times = onSeek != null, links = onOpenUrl != null)
    return buildAnnotatedString {
        pieces.forEach { piece ->
            when (piece) {
                is TextPiece.Plain -> append(piece.value)
                is TextPiece.Time -> withLink(
                    LinkAnnotation.Clickable("t:${piece.seconds}", styles) { onSeek?.invoke(piece.seconds) }
                ) { append(piece.value) }
                is TextPiece.Link -> withLink(
                    LinkAnnotation.Clickable(
                        "u:${piece.value}",
                        TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                    ) { onOpenUrl?.invoke(piece.value) }
                ) { append(piece.value) }
            }
        }
    }
}
