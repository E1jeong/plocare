package com.senplo.plocare.notification

import androidx.compose.runtime.Composable

/** No replacement notifications on this platform yet. */
@Composable
actual fun rememberNotificationPermission(): NotificationPermission? = null
