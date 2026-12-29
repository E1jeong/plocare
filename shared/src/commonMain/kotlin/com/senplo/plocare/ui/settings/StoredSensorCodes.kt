package com.senplo.plocare.ui.settings

import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.network.CreateClaimResponse
import com.senplo.plocare.network.PurifierSetup
import com.senplo.plocare.sensor.SensorCodeRefusedException
import com.senplo.plocare.sensor.SensorCodeStore
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorSetupSession

/** The stored label codes of one registered purifier, for the flow test and the calibration. */
internal class StoredSensorCodes(
    private val store: SensorCodeStore,
    private val purifierId: String,
    /**
     * Reads the sensors of the purifier from the server; null without an answer. An earlier list does not count,
     * because another phone can have replaced the sensor since.
     */
    private val readSensors: suspend () -> List<PurifierSensor>?,
) {
    sealed interface Lookup {
        data class Found(val label: SensorLabel) : Lookup

        data object None : Lookup

        /** There is a code, but the server did not tell whether its sensor still is the one of this purifier. */
        data object Unconfirmed : Lookup
    }

    suspend fun find(): Lookup {
        if (!store.hasCodeFor(purifierId)) return Lookup.None
        val sensors = readSensors() ?: return Lookup.Unconfirmed
        return store.find(purifierId, sensors.names())?.let(Lookup::Found) ?: Lookup.None
    }

    /** Call only after the sensor accepted [label]. */
    suspend fun save(label: SensorLabel, sensors: List<PurifierSensor>) = store.save(label, purifierId, sensors.names())

    suspend fun deleteRefused(label: SensorLabel): Boolean = store.deleteRefused(label)
}

private fun List<PurifierSensor>.names(): List<String> = map { it.bluetoothName }

/** Step 2 of the wizard. The code is stored at once when the sensor is one of [purifier]; another one is not its sensor yet. */
internal suspend fun SensorSetupSession.connect(
    label: SensorLabel,
    purifier: PurifierDevice?,
    codes: SensorCodeStore?,
    onFound: () -> Unit,
) {
    try {
        connect(label, onFound)
    } catch (e: SensorCodeRefusedException) {
        codes?.deleteRefused(label)
        throw e
    }
    if (purifier != null && purifier.sensors.any { it.hasName(label.name) }) {
        codes?.save(label, purifier.id, purifier.sensors.names())
    }
}

/**
 * Gives the [claim] for the purifier [purifierId] to the sensor, stores its label code, and waits until the server has
 * the sensor. It then took the place of the [earlier] sensors, so their codes go.
 */
internal suspend fun PurifierSetup.registerSensor(
    setup: SensorSetupSession,
    label: SensorLabel,
    claim: CreateClaimResponse,
    purifierId: String,
    earlier: List<PurifierSensor>,
    codes: SensorCodeStore?,
) {
    setup.writeClaim(label, claim.claimToken)
    // The sensor can register later than the app waits.
    codes?.save(label, purifierId, earlier.names())
    awaitRegistration(claim.claimId)
    codes?.save(label, purifierId, earlier.names(), replaces = true)
}
