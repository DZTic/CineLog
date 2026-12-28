package com.example.ui.components

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.res.stringResource
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Offers to undo an immediate deletion (#182). */
class UndoSnackbarController(
    private val hostState: SnackbarHostState,
    private val scope: CoroutineScope,
    private val undoLabel: String
) {
    /** Replaces the previous offer, if any: only the latest deletion can be undone. */
    fun show(message: String, onUndo: () -> Unit) {
        hostState.currentSnackbarData?.dismiss()
        scope.launch {
            val result = hostState.showSnackbar(message, undoLabel, duration = SnackbarDuration.Long)
            if (result == SnackbarResult.ActionPerformed) onUndo()
        }
    }
}

@Composable
fun rememberUndoSnackbarController(hostState: SnackbarHostState): UndoSnackbarController {
    val scope = rememberCoroutineScope()
    val undoLabel = stringResource(R.string.action_undo)
    return remember(hostState, scope, undoLabel) { UndoSnackbarController(hostState, scope, undoLabel) }
}
