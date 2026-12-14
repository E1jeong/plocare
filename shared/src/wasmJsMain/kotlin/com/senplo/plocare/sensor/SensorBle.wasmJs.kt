package com.senplo.plocare.sensor

import kotlin.time.Duration

actual val sensorBleSupported: Boolean = false

actual suspend fun connectSensor(name: String, timeout: Duration, onFound: () -> Unit): SensorLink =
    throw UnsupportedOperationException("Sensor BLE is not available on this platform")

actual suspend fun scanSensors(duration: Duration): List<NearbySensor> =
    throw UnsupportedOperationException("Sensor BLE is not available on this platform")
