package net.alummahnow.feature.upload

import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.ui.graphics.vector.ImageVector

/** A file with a cross in it: Material's file outline has none. */
internal val FileGoneIcon: ImageVector by lazy {
    materialIcon("Outlined.FileGone") {
        materialPath {
            moveTo(14f, 2f)
            horizontalLineTo(6f)
            curveTo(4.9f, 2f, 4f, 2.9f, 4f, 4f)
            verticalLineToRelative(16f)
            curveToRelative(0f, 1.1f, 0.9f, 2f, 2f, 2f)
            horizontalLineToRelative(12f)
            curveToRelative(1.1f, 0f, 2f, -0.9f, 2f, -2f)
            verticalLineTo(8f)
            close()
            moveTo(6f, 20f)
            verticalLineTo(4f)
            horizontalLineToRelative(7f)
            verticalLineToRelative(5f)
            horizontalLineToRelative(5f)
            verticalLineToRelative(11f)
            close()
        }
        materialPath {
            moveTo(9.9f, 11f)
            lineToRelative(2.1f, 2.1f)
            lineToRelative(2.1f, -2.1f)
            lineToRelative(1.4f, 1.4f)
            lineToRelative(-2.1f, 2.1f)
            lineToRelative(2.1f, 2.1f)
            lineToRelative(-1.4f, 1.4f)
            lineToRelative(-2.1f, -2.1f)
            lineToRelative(-2.1f, 2.1f)
            lineToRelative(-1.4f, -1.4f)
            lineToRelative(2.1f, -2.1f)
            lineToRelative(-2.1f, -2.1f)
            close()
        }
    }
}
