package com.senplo.plocare.ui.settings

import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.sensor.FakeSensor
import com.senplo.plocare.sensor.SensorCalibration
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorSetupSession
import com.senplo.plocare.sensor.SensorUsage
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

class FlowMeasurementTest {
    private val label = SensorLabel("SENPLO_E0EFF4", "abcd1234")
    private val registered = listOf(PurifierSensor("d1", "A1B2C3E0EFF4"))

    /** Detection running, with Kv, and [flowing]. */
    private fun usage(onMillis: Long, volumeMl: Long, flowing: Boolean = false, hasKv: Boolean = true, running: Boolean = true) = SensorUsage(
        flags = (if (running) 1 else 0) + (if (hasKv) 2 else 0) + (if (flowing) 4 else 0),
        unsentRecords = 0, onMillisTotal = onMillis, volumeMlTotal = volumeMl, lastEventAt = 0, flowMlPerMinute = if (hasKv) 1_500 else 0,
    )

    private fun session(sensor: FakeSensor) = SensorSetupSession { _, onFound -> onFound(); sensor }

    private fun test(sensor: FakeSensor, sensors: List<PurifierSensor> = registered, showsAmount: Boolean = true) =
        FlowTestController(session(sensor), sensors, showsAmount, duration = 250.milliseconds, pollInterval = 20.milliseconds)

    @Test
    fun resultIsTheDifferenceOfTheTwoReadings() {
        val start = usage(1_000_000, 25_000)
        assertEquals(FlowTestResult.Measured(1.2, 1.5), flowTestResult(start, usage(1_048_000, 26_200)))
        assertEquals(FlowTestResult.NoWater, flowTestResult(start, start))
        assertEquals(FlowTestResult.Uncalibrated(30_000), flowTestResult(usage(0, 0, hasKv = false), usage(30_000, 0, hasKv = false)))
        // A rate that arrived during the test would count only a part of the water.
        assertEquals(FlowTestResult.Uncalibrated(30_000), flowTestResult(usage(0, 0, hasKv = false), usage(30_000, 100)))
        assertEquals(FlowTestResult.SensorRestarted, flowTestResult(start, usage(10, 0)))
    }

    @Test
    fun tankTestTellsOnlyWhetherWaterWasDetected(): Unit = runBlocking {
        val start = usage(1_000_000, 25_000)
        assertEquals(FlowTestResult.WaterDetected, flowTestResult(start, usage(1_048_000, 26_200), showsAmount = false))
        assertEquals(
            FlowTestResult.WaterDetected,
            flowTestResult(usage(0, 0, hasKv = false), usage(30_000, 0, hasKv = false), showsAmount = false),
        )
        assertEquals(FlowTestResult.NoWater, flowTestResult(start, start, showsAmount = false))
        assertEquals(FlowTestResult.SensorRestarted, flowTestResult(start, usage(10, 0), showsAmount = false))

        val test = test(FakeSensor("abcd1234", usages = listOf(usage(0, 0), usage(0, 0), usage(60_000, 1_500, flowing = true))), showsAmount = false)
        test.connect(label)
        test.run()
        assertEquals(FlowTestResult.WaterDetected, assertIs<FlowTestState.Done>(test.state).result)
    }

    @Test
    fun testShowsOnlyWhetherWaterIsDetectedAndThenTheResult(): Unit = runBlocking {
        val test = test(FakeSensor("abcd1234", usages = listOf(usage(0, 0), usage(0, 0), usage(60_000, 1_500, flowing = true))))
        assertEquals(FlowTestState.NeedsSensor, test.state)
        test.connect(label)
        assertEquals(FlowTestState.Ready, test.state)
        val seen = mutableSetOf<Boolean?>()
        val run = launch { test.run() }
        withTimeout(5_000) {
            while (run.isActive) {
                (test.state as? FlowTestState.Running)?.let { seen += it.waterFlowing }
                yield()
            }
        }
        assertTrue(true in seen)
        assertIs<FlowTestResult.Measured>(assertIs<FlowTestState.Done>(test.state).result)
    }

    @Test
    fun connectRefusesASensorThatCannotRunTheTest(): Unit = runBlocking {
        fun message(test: FlowTestController) = assertIs<FlowTestState.Failed>(test.state).message

        val old = test(FakeSensor("abcd1234"))
        old.connect(label)
        assertTrue("펌웨어" in message(old))

        val notRunning = test(FakeSensor("abcd1234", usages = listOf(usage(0, 0, running = false))))
        notRunning.connect(label)
        assertEquals(DETECTION_OFF_MESSAGE, message(notRunning))

        val other = test(FakeSensor("abcd1234"), sensors = listOf(PurifierSensor("d2", "A1B2C3000001")))
        other.connect(label)
        assertTrue("SENPLO_000001" in message(other))
        assertNull(other.label)
    }

    private fun calibration(sensor: FakeSensor, timeLimit: Duration = 5.minutes, submit: suspend (SensorCalibration) -> Int) =
        FlowCalibrationController(session(sensor), label, submit, timeLimit)

    private suspend fun FlowCalibrationController.measure(volumeMl: Int) = kotlinx.coroutines.coroutineScope {
        val begin = launch { begin() }
        withTimeout(5_000) { while (state !is FlowCalibrationState.Filling) yield() }
        begin.cancel()
        begin.join()
        finish(volumeMl)
    }

    @Test
    fun calibrationSendsTheMeasurementAndCanSendItAgain(): Unit = runBlocking {
        val measured = SensorCalibration(events = 1, onMillis = 40_000, volumeMl = 1_000)
        val sent = mutableListOf<SensorCalibration>()
        val calibration = calibration(FakeSensor("abcd1234", usages = listOf(usage(0, 0)), measured = measured)) {
            sent += it
            if (sent.size == 1) error("offline")
            1_500
        }
        calibration.measure(1_000)
        val failed = assertIs<FlowCalibrationState.Failed>(calibration.state)
        calibration.upload(assertNotNull(failed.measured))
        assertEquals(FlowCalibrationState.Done(1_500, limited = false), calibration.state)
        assertEquals(listOf(measured, measured), sent)
    }

    @Test
    fun calibrationTellsWhyItCannotFinish(): Unit = runBlocking {
        val dry = calibration(FakeSensor("abcd1234", usages = listOf(usage(0, 0)), measured = SensorCalibration(0, 0, 500))) { error("not sent") }
        dry.measure(500)
        assertEquals(FlowCalibrationState.Failed(CALIBRATION_NO_WATER_MESSAGE), dry.state)

        val limited = calibration(FakeSensor("abcd1234", usages = listOf(usage(0, 0)), measured = SensorCalibration(1, 10_000, 500))) { 1_800 }
        limited.measure(500)
        assertEquals(FlowCalibrationState.Done(1_800, limited = true), limited.state)

        fun message(calibration: FlowCalibrationController) = assertIs<FlowCalibrationState.Failed>(calibration.state).message
        val busy = calibration(FakeSensor("abcd1234", usages = listOf(usage(0, 0)))) { 0 }
        busy.begin()
        assertTrue("1분 뒤" in message(busy))
        val old = calibration(FakeSensor("abcd1234")) { 0 }
        old.begin()
        assertTrue("펌웨어" in message(old))
        val measured = SensorCalibration(1, 40_000, 500)
        val late = calibration(FakeSensor("abcd1234", usages = listOf(usage(0, 0)), measured = measured), timeLimit = 50.milliseconds) { 0 }
        late.begin()
        assertTrue("5분" in message(late))
        // The sensor has no calibration either, e.g. after it dropped the old one.
        val lost = calibration(FakeSensor("abcd1234", usages = listOf(usage(0, 0)), measured = measured)) { 0 }
        lost.finish(500)
        assertTrue("5분" in message(lost))
    }

    @Test
    fun calibrationTakesOnlyVolumesTheSensorAccepts() {
        assertEquals(100, calibrationVolume("100"))
        assertEquals(5_000, calibrationVolume("5000"))
        assertNull(calibrationVolume("99"))
        assertNull(calibrationVolume("5001"))
        assertNull(calibrationVolume(""))
        assertEquals(listOf("500 mL", "1 L", "2 L"), calibrationVolumesMl.map(::volumeLabel))
    }
}
