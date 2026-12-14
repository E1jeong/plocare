package com.senplo.plocare.sensor

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** True where this platform has a BLE transport to the sensor; elsewhere the caller renders its fallback. */
expect val sensorBleSupported: Boolean

/**
 * Scans for the sensor advertising [name] (`SENPLO_XXXXXX` from its label), connects, and maps the endpoints.
 * The caller holds the Bluetooth permissions. Throws [SensorException] when the sensor is not found in [timeout].
 * [onFound] runs once the sensor advertises, before the connect.
 */
expect suspend fun connectSensor(name: String, timeout: Duration = 20.seconds, onFound: () -> Unit = {}): SensorLink

/** A sensor seen advertising during [scanSensors]; [rssi] is the strongest reading in dBm. */
data class NearbySensor(val name: String, val rssi: Int)

/**
 * Scans [duration] for sensors advertising the `SENPLO_` name and returns them, strongest signal first.
 * The caller holds the Bluetooth permissions. A sensor with an open link does not advertise, so it is not listed.
 */
expect suspend fun scanSensors(duration: Duration = 5.seconds): List<NearbySensor>
