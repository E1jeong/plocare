package com.senplo.plocare.ui.consumer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.serverFailureMessage
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme

/** A value that is read from the server; sample data is always [Ready]. */
sealed interface RemoteState<out T> {
    data object Loading : RemoteState<Nothing>

    data class Ready<T>(val value: T) : RemoteState<T>

    data class Failed(val message: String) : RemoteState<Nothing>
}

internal val <T> RemoteState<T>.valueOrNull: T? get() = (this as? RemoteState.Ready)?.value

/** The next state after reading again; a failure keeps a value that was read before. */
internal suspend fun <T> RemoteState<T>.reread(read: suspend () -> T): RemoteState<T> = try {
    RemoteState.Ready(read())
} catch (e: ApiException) {
    if (this is RemoteState.Ready) this else RemoteState.Failed(e.serverFailureMessage())
}

/** Shows [content] once the value is there; until then a progress mark, or the failure with `다시 시도`. */
@Composable
internal fun <T> RemoteContent(state: RemoteState<T>, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    when (state) {
        RemoteState.Loading -> Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(28.dp).semantics { contentDescription = "불러오는 중" },
                color = PloCareColor.GradientMain,
                strokeWidth = 3.dp,
            )
        }
        is RemoteState.Failed -> Column(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = state.message,
                style = PloCareTheme.typography.labelLarge,
                color = PloCareColor.Black60Body,
                textAlign = TextAlign.Center,
            )
            PloCareButton(text = "다시 시도", onClick = onRetry, size = PloCareButtonSize.Small)
        }
        is RemoteState.Ready -> content(state.value)
    }
}
