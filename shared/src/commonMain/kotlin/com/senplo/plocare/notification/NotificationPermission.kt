package com.senplo.plocare.notification

import androidx.compose.runtime.Composable

/** Permission to show notifications. */
interface NotificationPermission {
    val granted: Boolean

    /** Asks the user; the system may answer "no" without asking, and then only [openSettings] helps. */
    fun request(onResult: (Boolean) -> Unit)

    fun openSettings()
}

/** Null on platforms where the app shows no notifications. */
@Composable
expect fun rememberNotificationPermission(): NotificationPermission?
