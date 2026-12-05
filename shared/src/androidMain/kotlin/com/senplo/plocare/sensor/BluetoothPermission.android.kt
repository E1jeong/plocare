package com.senplo.plocare.sensor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat

// Android 12+ uses the Bluetooth permissions; older versions need location to scan for BLE devices.
private val requiredPermissions: Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }

@Composable
actual fun rememberBluetoothPermission(): BluetoothPermission {
    val context = LocalContext.current
    val pending = remember { arrayOfNulls<(Boolean) -> Unit>(1) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val callback = pending[0]
        pending[0] = null
        callback?.invoke(result.isNotEmpty() && result.values.all { it })
    }
    return remember(context, launcher) {
        object : BluetoothPermission {
            override val granted: Boolean get() = context.hasAll(requiredPermissions)

            override fun request(onResult: (Boolean) -> Unit) {
                if (granted) return onResult(true)
                pending[0] = onResult
                launcher.launch(requiredPermissions)
            }
        }
    }
}

private fun Context.hasAll(permissions: Array<String>): Boolean =
    permissions.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
