package com.senplo.plocare.sensor

import androidx.compose.runtime.Composable

/** Runtime permission for scanning and connecting to the sensor. */
interface BluetoothPermission {
    val granted: Boolean

    /** Asks the user when needed; [onResult] receives true when every required permission is granted. */
    fun request(onResult: (Boolean) -> Unit)
}

@Composable
expect fun rememberBluetoothPermission(): BluetoothPermission
