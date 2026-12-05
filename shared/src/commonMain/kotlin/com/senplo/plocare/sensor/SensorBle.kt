package com.senplo.plocare.sensor

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** True where this platform has a BLE transport to the sensor; elsewhere the caller renders its fallback. */
expect val sensorBleSupported: Boolean

/**
 * Scans for the sensor advertising [name] (`SENPLO_XXXXXX` from its label), connects, and maps the endpoints.
 * The caller holds the Bluetooth permissions. Throws [SensorException] when the sensor is not found in [timeout].
 */
expect suspend fun connectSensor(name: String, timeout: Duration = 20.seconds): SensorLink
