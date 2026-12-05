package com.senplo.plocare.sensor

import androidx.compose.runtime.Composable

/** No sensor BLE on this platform ([sensorBleSupported] is false). */
@Composable
actual fun rememberBluetoothPermission(): BluetoothPermission = NoBluetoothPermission

private object NoBluetoothPermission : BluetoothPermission {
    override val granted: Boolean = false

    override fun request(onResult: (Boolean) -> Unit) = onResult(false)
}
