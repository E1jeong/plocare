package com.senplo.plocare.ui.settings

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.sensor.CalibrationLostException
import com.senplo.plocare.sensor.SensorCalibration
import com.senplo.plocare.sensor.SensorCodeRefusedException
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorProtocol
import com.senplo.plocare.sensor.SensorSetupSession
import com.senplo.plocare.sensor.SensorUsage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** What flowed between the first and the last `REQ_USAGE` of the 1-minute test. */
internal sealed interface FlowTestResult {
    data class Measured(val liters: Double, val litersPerMinute: Double) : FlowTestResult

    /** The sensor saw water but has no flow rate yet, so it cannot tell the amount. */
    data class Uncalibrated(val waterMillis: Long) : FlowTestResult

    /** The sensor saw water, but the amount is not told ([visibleResult]). */
    data object WaterDetected : FlowTestResult

    data object NoWater : FlowTestResult

    /** The totals went back: the sensor restarted during the test. */
    data object SensorRestarted : FlowTestResult
}

/** What the sensor measured; [visibleResult] decides how much of it the user sees. */
internal fun flowTestResult(start: SensorUsage, end: SensorUsage): FlowTestResult {
    val waterMillis = end.onMillisTotal - start.onMillisTotal
    val volumeMl = end.volumeMlTotal - start.volumeMlTotal
    return when {
        waterMillis < 0 || volumeMl < 0 -> FlowTestResult.SensorRestarted
        waterMillis == 0L -> FlowTestResult.NoWater
        !start.hasFlowRate || !end.hasFlowRate -> FlowTestResult.Uncalibrated(waterMillis)
        else -> FlowTestResult.Measured(volumeMl / 1_000.0, volumeMl * 60.0 / waterMillis)
    }
}

internal sealed interface FlowTestState {
    /** Looks for the stored label code of the registered sensor. */
    data object LookingUp : FlowTestState

    data object NeedsSensor : FlowTestState

    data class Connecting(val sensorName: String) : FlowTestState

    data object Ready : FlowTestState

    /** [waterFlowing] is null while the sensor has not answered. */
    data class Running(val elapsedMillis: Long, val waterFlowing: Boolean?) : FlowTestState

    data object Finishing : FlowTestState

    /** Show [result] only through [visibleResult]. */
    data class Done(val result: FlowTestResult) : FlowTestState

    data class Failed(val message: String) : FlowTestState
}

/**
 * The 1-minute flow test on one sensor. [sensors] gives the registered sensors of the purifier; when there are any,
 * only they are accepted, because the result is shown for this purifier. They are read again for every connection and
 * test, because the purifier list can arrive after this screen. [codes] are the stored label codes of the purifier;
 * null leaves only the scan.
 */
@Stable
internal class FlowTestController(
    private val setup: SensorSetupSession,
    private val sensors: () -> List<PurifierSensor> = { emptyList() },
    private val duration: Duration = FLOW_TEST_MILLIS.milliseconds,
    private val pollInterval: Duration = 3.seconds,
    private val codes: StoredSensorCodes? = null,
) {
    // The scan step would ask for the camera, so it waits for the lookup.
    var state by mutableStateOf(if (codes == null) FlowTestState.NeedsSensor else FlowTestState.LookingUp)
        private set

    /** Whether the user can scan another label from here; a running test is stopped first. */
    val canChooseSensor: Boolean
        get() = when (state) {
            FlowTestState.NeedsSensor, is FlowTestState.Running, FlowTestState.Finishing -> false
            // `다시 시도` leads to the scan already.
            is FlowTestState.Failed -> label != null
            else -> true
        }

    /** Why the user has to scan; null when nothing went wrong. */
    var scanReason by mutableStateOf<String?>(null)
        private set

    var label by mutableStateOf<SensorLabel?>(null)
        private set

    private var codeStored = false

    /** The stored label of the registered sensor; without one the user has to scan. */
    suspend fun findStored(): SensorLabel? {
        state = FlowTestState.LookingUp
        val lookup = codes?.find()
        if (lookup is StoredSensorCodes.Lookup.Found) return lookup.label
        chooseOtherSensor()
        if (lookup == StoredSensorCodes.Lookup.Unconfirmed) scanReason = SENSOR_UNCONFIRMED_MESSAGE
        return null
    }

    /**
     * Connects and reads the usage once, so that a sensor without this function says so before the water runs.
     * [stored] is true for a label from [findStored], which checked it with a list that [sensors] may not have yet.
     */
    suspend fun connect(label: SensorLabel, stored: Boolean = false) {
        this.label = null
        if (!stored && refusesOtherSensor(label)) return
        this.label = label
        codeStored = stored
        state = FlowTestState.Connecting(label.name)
        guarded(label) {
            setup.connect(label)
            storeCode(label)
            state = if (setup.usage(label).detectionRunning) {
                FlowTestState.Ready
            } else {
                FlowTestState.Failed(DETECTION_OFF_MESSAGE)
            }
        }
    }

    suspend fun run() {
        val label = label ?: return
        if (refusesOtherSensor(label)) return
        state = FlowTestState.Running(0L, null)
        guarded(label) {
            val start = setup.usage(label)
            storeCode(label)
            val started = TimeSource.Monotonic.markNow()
            var waterFlowing: Boolean? = start.waterFlowing
            coroutineScope {
                val polling = launch {
                    while (true) {
                        delay(pollInterval)
                        // A cancelled exchange would drop the link right before the last reading.
                        waterFlowing = withContext(NonCancellable) { runCatching { setup.usage(label).waterFlowing }.getOrNull() }
                    }
                }
                while (started.elapsedNow() < duration) {
                    delay(TICK_MILLIS)
                    state = FlowTestState.Running(started.elapsedNow().inWholeMilliseconds, waterFlowing)
                }
                polling.cancelAndJoin()
            }
            state = FlowTestState.Finishing
            state = FlowTestState.Done(flowTestResult(start, setup.usage(label)))
        }
    }

    /** Back to the start of the test, e.g. after the user stopped it. */
    fun reset() {
        state = if (label == null) FlowTestState.NeedsSensor else FlowTestState.Ready
    }

    fun chooseOtherSensor() {
        label = null
        scanReason = null
        state = FlowTestState.NeedsSensor
    }

    /** [label] is the sensor that the next attempt connects to. */
    fun fail(message: String, label: SensorLabel? = this.label) {
        this.label = label
        state = FlowTestState.Failed(message)
    }

    /** The sensor accepted [label]. Without a list yet, the next test stores its code. */
    private suspend fun storeCode(label: SensorLabel) {
        val registered = sensors()
        if (codes == null || codeStored || registered.none { it.hasName(label.name) }) return
        codes.save(label, registered)
        codeStored = true
    }

    private fun refusesOtherSensor(label: SensorLabel): Boolean {
        val registered = sensors()
        if (registered.isEmpty() || registered.any { it.hasName(label.name) }) return false
        this.label = null
        state = FlowTestState.Failed(otherSensorMessage(registered))
        return true
    }

    private suspend fun guarded(label: SensorLabel, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is SensorCodeRefusedException && codes?.deleteRefused(label) == true) {
                chooseOtherSensor()
                scanReason = STORED_CODE_REFUSED_MESSAGE
            } else {
                state = FlowTestState.Failed(e.sensorFailureMessage())
            }
        }
    }
}

internal const val STORED_CODE_REFUSED_MESSAGE =
    "저장해 둔 라벨 코드를 센서가 받지 않아서 지웠어요. 센서 라벨을 다시 비춰 주세요."

internal const val SENSOR_UNCONFIRMED_MESSAGE =
    "서버에서 이 정수기의 센서를 확인하지 못했어요. 인터넷에 연결한 뒤 이 화면을 다시 열거나, 센서 라벨을 비춰 주세요."

/** The sensor name is `SENPLO_` and the last 3 bytes of the MAC address that the server has. */
internal fun PurifierSensor.hasName(name: String): Boolean = bluetoothName == name.uppercase()

internal val PurifierSensor.bluetoothName: String
    get() = SensorProtocol.NAME_PREFIX + mac.filter { it.isLetterOrDigit() }.takeLast(6).uppercase()

internal fun otherSensorMessage(sensors: List<PurifierSensor>): String =
    "이 정수기에 등록한 센서가 아니에요. 라벨 이름이 ${sensors.joinToString(", ") { it.bluetoothName }}인 센서를 골라 주세요."

internal const val DETECTION_OFF_MESSAGE =
    "센서가 아직 물을 감지할 준비가 되지 않았어요. 물을 잠그고 잠시 뒤에 다시 시도해 주세요. 계속 안 되면 센서 전원을 껐다 켜 주세요."

internal sealed interface FlowCalibrationState {
    data object Choosing : FlowCalibrationState

    data object Starting : FlowCalibrationState

    data class Filling(val secondsLeft: Int) : FlowCalibrationState

    data object Sending : FlowCalibrationState

    /** [limited] when the server moved the measured flow into its allowed range. */
    data class Done(val flowMlPerMinute: Int, val limited: Boolean) : FlowCalibrationState

    /** [measured] is kept when only the upload failed, so that the user does not have to measure again. */
    data class Failed(val message: String, val measured: SensorCalibration? = null) : FlowCalibrationState
}

/**
 * Flow calibration with a known amount of water. The sensor only measures; [submit] sends the measurement to the
 * server, which computes the flow rate in mL/min and gives it to the sensor with the next upload.
 */
@Stable
internal class FlowCalibrationController(
    private val setup: SensorSetupSession,
    private val label: SensorLabel,
    private val submit: suspend (SensorCalibration) -> Int,
    private val timeLimit: Duration = CALIBRATION_TIME_LIMIT,
) {
    var state by mutableStateOf<FlowCalibrationState>(FlowCalibrationState.Choosing)
        private set

    /** Starts measuring and counts down until the sensor drops the calibration; cancel it before [finish]. */
    suspend fun begin() {
        state = FlowCalibrationState.Starting
        guarded {
            setup.beginCalibration(label)
            val started = TimeSource.Monotonic.markNow()
            while (true) {
                val left = timeLimit - started.elapsedNow()
                if (left <= Duration.ZERO) break
                state = FlowCalibrationState.Filling(((left.inWholeMilliseconds + 999) / 1_000).toInt())
                delay(TICK_MILLIS)
            }
            throw CalibrationLostException()
        }
    }

    suspend fun finish(volumeMl: Int) {
        state = FlowCalibrationState.Sending
        guarded {
            val measured = setup.endCalibration(label, volumeMl)
            if (measured.hasWater) upload(measured) else state = FlowCalibrationState.Failed(CALIBRATION_NO_WATER_MESSAGE)
        }
    }

    suspend fun upload(measured: SensorCalibration) {
        state = FlowCalibrationState.Sending
        state = try {
            val flow = submit(measured)
            val raw = measured.volumeMl * 60_000.0 / measured.onMillis
            FlowCalibrationState.Done(flow, limited = abs(raw - flow) > 1.0)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            FlowCalibrationState.Failed(e.sensorFailureMessage(), measured)
        }
    }

    fun reset() {
        state = FlowCalibrationState.Choosing
    }

    private suspend fun guarded(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            state = FlowCalibrationState.Failed(e.sensorFailureMessage())
        }
    }
}

/** The sensor drops a calibration 5 minutes after its start. */
internal val CALIBRATION_TIME_LIMIT = 5.minutes

internal const val CALIBRATION_NO_WATER_MESSAGE =
    "센서가 물을 감지하지 못했어요. 이 정수기의 물을 받았는지 확인하고 처음부터 다시 해 주세요."

/** The amounts that a measuring cup or a water bottle holds. */
internal val calibrationVolumesMl = listOf(500, 1_000, 2_000)

internal fun calibrationVolume(text: String): Int? = text.toIntOrNull()?.takeIf { it in SensorProtocol.CALIBRATION_VOLUME_ML }

internal fun volumeLabel(ml: Int): String = if (ml % 1_000 == 0) "${ml / 1_000} L" else "$ml mL"

private const val TICK_MILLIS = 100L
