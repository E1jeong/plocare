package com.senplo.plocare.sensor

import com.juul.kable.DiscoveredCharacteristic
import com.juul.kable.Filter
import com.juul.kable.GattStatusException
import com.juul.kable.Peripheral
import com.juul.kable.Scanner
import com.juul.kable.UnmetRequirementException
import com.juul.kable.WriteType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.uuid.Uuid

actual val sensorBleSupported: Boolean = true

actual suspend fun connectSensor(name: String, timeout: Duration, onFound: () -> Unit): SensorLink {
    val advertisement = try {
        withTimeoutOrNull(timeout) {
            Scanner { filters { match { this.name = Filter.Name.Exact(name) } } }.advertisements.first()
        }
    } catch (e: UnmetRequirementException) {
        throw BluetoothUnavailableException(e)
    } ?: throw SensorNotFoundException(name)
    onFound()

    // Android often fails a connect with the generic GATT status 133; the contract says to retry a few times.
    var attempt = 1
    while (true) {
        val peripheral = Peripheral(advertisement)
        try {
            peripheral.connect()
            return KableSensorLink(peripheral, mapEndpoints(peripheral))
        } catch (e: Throwable) {
            withContext(NonCancellable) { runCatching { peripheral.disconnect() } }
            peripheral.close()
            if (e is CancellationException || attempt >= CONNECT_ATTEMPTS) throw e
        }
        attempt++
        delay(CONNECT_RETRY_DELAY)
    }
}

actual suspend fun scanSensors(duration: Duration): List<NearbySensor> {
    val strongest = mutableMapOf<String, Int>()
    try {
        withTimeoutOrNull(duration) {
            Scanner { filters { match { name = Filter.Name.Prefix(SensorProtocol.NAME_PREFIX) } } }
                .advertisements
                .collect { advertisement ->
                    val name = advertisement.name ?: return@collect
                    strongest[name] = maxOf(strongest[name] ?: Int.MIN_VALUE, advertisement.rssi)
                }
        }
    } catch (e: UnmetRequirementException) {
        throw BluetoothUnavailableException(e)
    }
    return strongest.map { (name, rssi) -> NearbySensor(name, rssi) }.sortedByDescending { it.rssi }
}

/** Maps each endpoint name from its User Description descriptor (`0x2901`); the UUIDs follow registration order. */
private suspend fun mapEndpoints(peripheral: Peripheral): Map<String, DiscoveredCharacteristic> {
    val service = peripheral.services.value
        ?.firstOrNull { it.serviceUuid == SERVICE_UUID }
        ?: throw SensorException("Sensor service not found")
    return service.characteristics.mapNotNull { characteristic ->
        characteristic.descriptors.firstOrNull { it.descriptorUuid == USER_DESCRIPTION_UUID }
            ?.let { peripheral.read(it).decodeToString() to characteristic }
    }.toMap()
}

private class KableSensorLink(
    private val peripheral: Peripheral,
    private val endpoints: Map<String, DiscoveredCharacteristic>,
) : SensorLink {
    override suspend fun exchange(endpoint: String, request: ByteArray): ByteArray {
        val characteristic = endpoints[endpoint] ?: throw SensorException("Endpoint $endpoint not found")
        try {
            peripheral.write(characteristic, request, WriteType.WithResponse)
        } catch (e: GattStatusException) {
            // Any other status can come from the phone or a lost link. Kable gives no status on iOS.
            if (e.status == GATT_INVALID_PDU) throw SensorRequestRefusedException(e)
            throw e
        }
        return peripheral.read(characteristic)
    }

    override suspend fun close() {
        withContext(NonCancellable) { runCatching { peripheral.disconnect() } }
        peripheral.close()
    }
}

private const val GATT_INVALID_PDU = 4
private const val CONNECT_ATTEMPTS = 3
private val CONNECT_RETRY_DELAY = 500.milliseconds
private val SERVICE_UUID = Uuid.parse(SensorProtocol.SERVICE_UUID)
private val USER_DESCRIPTION_UUID = Uuid.parse("00002901-0000-1000-8000-00805f9b34fb")
