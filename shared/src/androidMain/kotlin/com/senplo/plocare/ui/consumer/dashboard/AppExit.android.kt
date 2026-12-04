package com.senplo.plocare.ui.consumer.dashboard

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
internal actual fun rememberAppExit(): (() -> Unit)? {
    val activity = LocalActivity.current ?: return null
    return remember(activity) { { activity.finish() } }
}
