package com.senplo.plocare.notification

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat

@Composable
actual fun rememberNotificationPermission(): NotificationPermission? {
    val context = LocalContext.current
    val pending = remember { arrayOfNulls<(Boolean) -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        val callback = pending[0]
        pending[0] = null
        callback?.invoke(allowed)
    }
    return remember(context, launcher) {
        object : NotificationPermission {
            override val granted: Boolean get() = NotificationManagerCompat.from(context).areNotificationsEnabled()

            override fun request(onResult: (Boolean) -> Unit) {
                // Before Android 13 there is nothing to ask; the user can only change the system settings.
                if (granted || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return onResult(granted)
                pending[0] = onResult
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }

            override fun openSettings() = context.startActivity(notificationSettings(context))
        }
    }
}

private fun notificationSettings(context: Context): Intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
} else {
    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
}
