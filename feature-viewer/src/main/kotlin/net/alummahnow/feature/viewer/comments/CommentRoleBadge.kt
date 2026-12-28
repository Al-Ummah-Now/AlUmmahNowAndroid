package net.alummahnow.feature.viewer.comments

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import net.alummahnow.core.bridge.viewer.CommentAuthorRole
import net.alummahnow.design.theme.LocalFanous
import net.alummahnow.design.theme.color
import net.alummahnow.feature.viewer.R

/** Beside a comment's author: the video's own channel (filled), or a channel named on it (the same shape, outlined). */
@Composable
internal fun CommentRoleBadge(role: CommentAuthorRole) {
    val creator = role == CommentAuthorRole.CREATOR
    val colors = LocalFanous.current.colors
    val shape = RoundedCornerShape(6.dp)
    Text(
        stringResource(if (creator) R.string.comment_role_creator else R.string.comment_role_collaborator),
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
        color = if (creator) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .then(
                if (creator) {
                    Modifier.background(MaterialTheme.colorScheme.primaryContainer, shape)
                } else {
                    Modifier.border(1.dp, colors.outline.color, shape)
                }
            )
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .testTag("comment-role-" + role.apiValue)
    )
}
