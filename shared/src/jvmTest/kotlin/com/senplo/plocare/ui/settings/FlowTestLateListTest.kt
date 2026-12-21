package com.senplo.plocare.ui.settings

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.SavedStateHandle
import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.navigation.loadedDevice
import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.network.PurifierServer
import com.senplo.plocare.sensor.FakeSensor
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorSetupSession
import com.senplo.plocare.sensor.SensorUsage
import com.senplo.plocare.ui.consumer.ConsumerDeviceSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** Android restored the flow test without the main screen, so the purifier list arrives while the test is open. */
class FlowTestLateListTest {
    private val label = SensorLabel("SENPLO_E0EFF4", "abcd1234")

    /** What the flow test route gives its screen. */
    private class Shown(val showsAmount: Boolean?, val sensors: List<PurifierSensor>, val test: FlowTestController)

    private inner class Fixture(scope: CoroutineScope, filtrationType: String, mac: String = "A1B2C3E0EFF4") {
        val listArrives = Job()
        var connections = 0
        lateinit var shown: Shown

        val server = FakeServer().apply {
            gate = listArrives
            on("GET /v1/purifiers", Answer(200, purifier(filtrationType, mac)))
            on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
            on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"))
        }
        private val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        private val setup = SensorSetupSession { _, onFound ->
            connections++
            onFound()
            FakeSensor("abcd1234", usages = listOf(usage(0, 0), usage(0, 0), usage(60_000, 1_500)))
        }

        private val clock = BroadcastFrameClock()
        private val recomposer = Recomposer(scope.coroutineContext + clock)
        private val composition = Composition(NoUi, recomposer)
        private val jobs = listOf(
            scope.launch(clock) { recomposer.runRecomposeAndApplyChanges() },
            scope.launch {
                while (true) {
                    Snapshot.sendApplyNotifications()
                    clock.sendFrame(System.nanoTime())
                    delay(1)
                }
            },
        )

        init {
            composition.setContent { shown = route() }
        }

        @Composable
        private fun route(): Shown {
            val device = session.loadedDevice("p1", retryAfter = 20.milliseconds)
            val sensors = device?.sensors.orEmpty()
            return Shown(
                flowTestShowsAmount(device, draft = null, awaitsDevice = true),
                sensors,
                rememberFlowTestController(setup, sensors, duration = 200.milliseconds),
            )
        }

        fun visibleResult() = assertIs<FlowTestState.Done>(shown.test.state).result.visibleResult(shown.showsAmount)

        fun offer() = calibrationOffer(shown.test.state, shown.sensors.any { it.hasName(label.name) }, shown.showsAmount)

        suspend fun receiveList() {
            listArrives.complete()
            until { shown.sensors.isNotEmpty() }
        }

        fun close() {
            composition.dispose()
            recomposer.cancel()
            jobs.forEach { it.cancel() }
        }
    }

    private fun withFixture(filtrationType: String, mac: String = "A1B2C3E0EFF4", block: suspend CoroutineScope.(Fixture) -> Unit): Unit =
        runBlocking {
            val fixture = Fixture(this, filtrationType, mac)
            try {
                block(fixture)
            } finally {
                fixture.close()
            }
        }

    @Test
    fun listThatArrivesDuringTheTestKeepsItRunningAndHidesTheTankAmount() = withFixture("tank") { fixture ->
        assertNull(fixture.shown.showsAmount)
        val test = fixture.shown.test
        test.connect(label)
        assertEquals(FlowTestState.Ready, test.state)
        assertEquals(CalibrationOffer.HIDDEN, fixture.offer())

        val run = launch { test.run() }
        until { test.state is FlowTestState.Running }
        fixture.receiveList()
        assertIs<FlowTestState.Running>(test.state)
        run.join()

        assertSame(test, fixture.shown.test)
        assertEquals(1, fixture.connections)
        assertEquals(FlowTestResult.WaterDetected, fixture.visibleResult())
        assertEquals(CalibrationOffer.BLOCKED, fixture.offer())
    }

    @Test
    fun directAmountAppearsOnceTheListArrives() = withFixture("direct") { fixture ->
        val test = fixture.shown.test
        test.connect(label)
        test.run()
        assertEquals(FlowTestResult.WaterDetected, fixture.visibleResult())
        assertEquals(CalibrationOffer.HIDDEN, fixture.offer())

        fixture.receiveList()
        assertEquals(FlowTestResult.Measured(1.5, 1.5), fixture.visibleResult())
        assertEquals(CalibrationOffer.AVAILABLE, fixture.offer())
        assertEquals(1, fixture.connections)
    }

    @Test
    fun listIsReadAgainAfterAFailure() = withFixture("tank") { fixture ->
        fixture.server.offline = true
        fixture.listArrives.complete()
        delay(100)
        assertNull(fixture.shown.showsAmount)

        fixture.server.offline = false
        until { fixture.shown.showsAmount == false }
        val calls = fixture.server.calls.size
        delay(100)
        assertEquals(calls, fixture.server.calls.size)
    }

    @Test
    fun anotherSensorIsRefusedFromTheNextTestOn() = withFixture("direct", mac = "A1B2C3000001") { fixture ->
        val test = fixture.shown.test
        test.connect(label)
        fixture.receiveList()
        assertEquals(FlowTestState.Ready, test.state)
        test.run()
        assertTrue("SENPLO_000001" in assertIs<FlowTestState.Failed>(test.state).message)
    }
}

private suspend fun until(condition: () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(1) }

private object NoUi : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
}

private fun usage(onMillis: Long, volumeMl: Long) = SensorUsage(
    flags = 3, unsentRecords = 0, onMillisTotal = onMillis, volumeMlTotal = volumeMl, lastEventAt = 0, flowMlPerMinute = 1_500,
)

private fun purifier(filtrationType: String, mac: String) = """[{"id":"p1","nickname":null,"model_code":"CHP-5711L",
 "catalog_model_id":null,"filtration_type":"$filtrationType","management_type":"self","prv_pressure_ckgf_cm2":null,
 "household_size":null,"address":null,"installed_on":"2026-12-01","filters":[],"devices":[{"id":"d1","mac":"$mac"}],
 "created_at":1797300000}]"""

private const val USAGE = """{"purifier_id":"p1","total_ml":12500,"today_ml":500,"daily_avg_ml":2500,"recent_daily":[],
 "last_seen_at":1797399000,"filters":[]}"""
