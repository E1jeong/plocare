package com.senplo.plocare.ui.consumer.dashboard

import androidx.compose.runtime.Composable

/** Returns an action that leaves the app, or null where Back does not exit an app (iOS, Desktop, Web). */
@Composable
internal expect fun rememberAppExit(): (() -> Unit)?
