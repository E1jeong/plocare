package com.senplo.plocare.ui.settings

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorSetupSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal sealed interface IdentifyState {
    data object Idle : IdentifyState

    data object Sending : IdentifyState

    data object Blinking : IdentifyState

    data class Failed(val message: String) : IdentifyState
}

/**
 * `센서 찾기` on step 2. It keeps its own state, so a sensor that cannot blink does not stop the setup: the sensor
 * stays connected in the draft, and the next request connects again when the link is gone.
 */
@Stable
internal class SensorIdentifier(
    private val setup: SensorSetupSession,
    private val blinkTime: Duration = IDENTIFY_BLINK_SECONDS.seconds,
) {
    var state by mutableStateOf<IdentifyState>(IdentifyState.Idle)
        private set

    /** Returns when the LED has stopped. Cancel it before another request to the sensor. */
    suspend fun blink(label: SensorLabel) {
        state = IdentifyState.Sending
        try {
            setup.identify(label, IDENTIFY_BLINK_SECONDS)
            state = IdentifyState.Blinking
            delay(blinkTime)
            state = IdentifyState.Idle
        } catch (e: CancellationException) {
            state = IdentifyState.Idle
            throw e
        } catch (e: Exception) {
            state = IdentifyState.Failed(e.sensorFailureMessage())
        }
    }

    fun fail(message: String) {
        state = IdentifyState.Failed(message)
    }

    fun reset() {
        state = IdentifyState.Idle
    }
}

internal const val IDENTIFY_BLINK_SECONDS = 10
