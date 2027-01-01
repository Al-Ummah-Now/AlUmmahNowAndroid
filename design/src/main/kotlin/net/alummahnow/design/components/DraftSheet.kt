package net.alummahnow.design.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import net.alummahnow.design.R
import net.alummahnow.design.theme.SheetStatusBarFollowsHeader

/** How many parts of a [DraftSheet] hold something that is not sent yet. */
private class SheetDrafts {
    var count by mutableIntStateOf(0)
}

private val LocalSheetDrafts = staticCompositionLocalOf<SheetDrafts?> { null }

/** Says that this part of a [DraftSheet] holds something the person wrote or chose, as long as [isWritten]. */
@Composable
fun HoldsDraft(isWritten: Boolean) {
    val drafts = LocalSheetDrafts.current ?: return
    if (isWritten) {
        DisposableEffect(drafts) {
            drafts.count++
            onDispose { drafts.count-- }
        }
    }
}

/**
 * A bottom sheet with a form. It opens fully. While a part of it holds a draft ([HoldsDraft]), a tap beside the sheet, a
 * swipe down or Back asks before it closes: a tap that misses a button never throws away what was typed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DraftSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    content: @Composable ColumnScope.() -> Unit
) {
    val drafts = remember { SheetDrafts() }
    // The sheet is a window with a memory of its own, which ends with it. What is typed is the page's: kept with that.
    val saved = LocalSaveableStateRegistry.current
    val asked = rememberSaveable { mutableStateOf(false) }
    var isAsked by asked
    val mayChange = remember(drafts, asked) {
        { value: SheetValue ->
            val isRefused = value == SheetValue.Hidden && drafts.count > 0
            if (isRefused) asked.value = true
            !isRefused
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = mayChange)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = {
            if (drafts.count > 0) {
                isAsked = true
                // Written just as the sheet began to close: it is hidden by now, and must be there for who keeps writing
                scope.launch { sheetState.show() }
            } else {
                onDismiss()
            }
        },
        sheetState = sheetState,
        containerColor = containerColor,
        modifier = modifier
    ) {
        SheetStatusBarFollowsHeader(sheetState)
        // Before the sheet's own Back, which would leave it drawn smaller after a refusal
        BackHandler(enabled = drafts.count > 0) { isAsked = true }
        CompositionLocalProvider(LocalSheetDrafts provides drafts, LocalSaveableStateRegistry provides saved) { content() }
    }
    if (isAsked) {
        ConfirmDialog(
            title = stringResource(R.string.aun_discard_title),
            message = stringResource(R.string.aun_discard_body),
            confirmLabel = stringResource(R.string.aun_discard),
            onConfirm = {
                isAsked = false
                onDismiss()
            },
            onDismiss = { isAsked = false }
        )
    }
}
