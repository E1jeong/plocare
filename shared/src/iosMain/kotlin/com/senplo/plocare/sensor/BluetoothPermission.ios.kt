package com.senplo.plocare.sensor

import androidx.compose.runtime.Composable

/** CoreBluetooth asks the user on first use (Info.plist `NSBluetoothAlwaysUsageDescription`). */
@Composable
actual fun rememberBluetoothPermission(): BluetoothPermission = SystemPromptedPermission

private object SystemPromptedPermission : BluetoothPermission {
    override val granted: Boolean = true

    override fun request(onResult: (Boolean) -> Unit) = onResult(true)
}
