package com.senplo.plocare.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.delay

private const val TOAST_VISIBLE_MILLIS = 2_000L

/** Time to reach a button in the toast. */
private const val TOAST_ACTION_VISIBLE_MILLIS = 8_000L

/** Two-button confirmation modal: purifier removal (360:3990), logout (558:2575), and account deletion (558:2584). */
@Composable
internal fun PloCareConfirmDialog(
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = "취소",
    confirmVariant: PloCareButtonVariant = PloCareButtonVariant.Primary,
    /** What the action applies to, set off above the [message]. */
    target: String? = null,
    /** Both buttons wait while the confirmed action runs. */
    busy: Boolean = false,
    /** Shown between the message and the buttons. */
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(16.dp)
    Dialog(onDismissRequest = { if (!busy) onDismiss() }) {
        Column(
            modifier = Modifier
                .width(320.dp)
                .background(colors.White, shape)
                .border(1.dp, colors.Black10, shape)
                .padding(start = 20.dp, top = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = typography.titleLarge,
                    color = colors.TextMain,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                if (target != null) {
                    Text(
                        text = target,
                        style = typography.bodyLarge,
                        color = colors.Primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
                Text(
                    text = message,
                    style = typography.labelMidMedium,
                    color = colors.GrayChateau,
                    textAlign = TextAlign.Center,
                )
            }
            content?.invoke(this)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PloCareButton(
                    text = dismissText,
                    onClick = onDismiss,
                    variant = PloCareButtonVariant.Secondary,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                )
                PloCareButton(
                    text = confirmText,
                    onClick = onConfirm,
                    variant = confirmVariant,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

internal class PloCareToastAction(val label: String, val onClick: () -> Unit)

@Stable
internal class PloCareToastState {
    var text by mutableStateOf<String?>(null)
        private set

    internal var action by mutableStateOf<PloCareToastAction?>(null)
        private set

    // A repeated text still restarts the visible time.
    internal var shownCount by mutableStateOf(0)
        private set

    /** With an [action] the toast stays longer. */
    fun show(text: String, action: PloCareToastAction? = null) {
        this.text = text
        this.action = action
        shownCount++
    }

    internal fun hide() {
        text = null
    }
}

@Composable
internal fun rememberToastState(): PloCareToastState = remember { PloCareToastState() }

/** Toast (358:3673): shows [state]'s text for two seconds. [wide] is the full-width Partner form (558:2759). */
@Composable
internal fun PloCareToastHost(state: PloCareToastState, modifier: Modifier = Modifier, wide: Boolean = false) {
    // Keeps the text on screen while the toast fades out.
    var lastText by remember { mutableStateOf("") }
    state.text?.let { lastText = it }
    AnimatedVisibility(visible = state.text != null, enter = fadeIn(), exit = fadeOut(), modifier = modifier) {
        Box(
            modifier = Modifier
                .then(if (wide) Modifier.fillMaxWidth() else Modifier)
                .background(
                    if (wide) Color.Black.copy(alpha = 0.8f) else PloCareColor.TextMain,
                    RoundedCornerShape(8.dp),
                )
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = lastText,
                    style = PloCareTheme.typography.labelMidMedium,
                    color = PloCareColor.White,
                    modifier = Modifier.weight(1f, fill = false),
                )
                state.action?.let { action ->
                    Text(
                        text = action.label,
                        style = PloCareTheme.typography.labelMid,
                        color = PloCareColor.GradientSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button) {
                                state.hide()
                                action.onClick()
                            }
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
    LaunchedEffect(state.shownCount) {
        if (state.text != null) {
            delay(if (state.action == null) TOAST_VISIBLE_MILLIS else TOAST_ACTION_VISIBLE_MILLIS)
            state.hide()
        }
    }
}
