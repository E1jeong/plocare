package com.senplo.plocare.ui.settings

import androidx.lifecycle.SavedStateHandle
import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.CreateClaimResponse
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.network.PurifierServer
import com.senplo.plocare.network.PurifierSetup
import com.senplo.plocare.network.SensorRegistrationException
import com.senplo.plocare.sensor.FakeSecretStorage
import com.senplo.plocare.sensor.FakeSensor
import com.senplo.plocare.sensor.SensorCodeRefusedException
import com.senplo.plocare.sensor.SensorCodeStore
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorLink
import com.senplo.plocare.sensor.SensorNotFoundException
import com.senplo.plocare.sensor.SensorSetupSession
import com.senplo.plocare.sensor.SensorUsage
import com.senplo.plocare.ui.consumer.ConsumerDeviceSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/** The label code on the phone: who stores it, and what the flow test does with it. */
class StoredSensorCodesTest {
    private val label = SensorLabel("SENPLO_E0EFF4", "abcd1234")
    private val other = SensorLabel("SENPLO_000001", "00000001")
    private val listed = listOf(PurifierSensor("d1", "A1B2C3E0EFF4"))
    private val storage = FakeSecretStorage()
    private val codes = SensorCodeStore(storage)

    private fun sensor(pop: String = "abcd1234", dropsHandshake: Boolean = false) =
        FakeSensor(pop, usages = listOf(USAGE), dropsHandshake = dropsHandshake)

    private fun setup(link: () -> SensorLink = { sensor() }) = SensorSetupSession { _, onFound -> onFound(); link() }

    /** The flow test of `p1`; [now] is what the server lists, null without an answer. */
    private fun flowTest(
        now: List<PurifierSensor>? = listed,
        shown: List<PurifierSensor> = now.orEmpty(),
        link: () -> SensorLink = { sensor() },
    ) = FlowTestController(setup(link), { shown }, duration = 50.milliseconds, codes = StoredSensorCodes(codes, "p1") { now })

    /** What the screen does when it opens. */
    private suspend fun FlowTestController.open() = findStored()?.let { connect(it, stored = true) }

    private suspend fun stored() = codes.find("p1", listed.map { it.bluetoothName })

    @Test
    fun aScanIsStoredOnlyAfterTheSensorAcceptedIt(): Unit = runBlocking {
        val refused = flowTest(link = { sensor(pop = "99999999") })
        refused.connect(label)
        assertIs<FlowTestState.Failed>(refused.state)
        assertNull(storage.value)

        val absent = flowTest(link = { throw SensorNotFoundException(label.name) })
        absent.connect(label)
        assertNull(storage.value)

        val test = flowTest()
        assertNull(test.findStored())
        assertEquals(FlowTestState.NeedsSensor, test.state)
        assertNull(test.scanReason)
        test.connect(label)
        assertEquals(FlowTestState.Ready, test.state)
        assertEquals(label, stored())
    }

    @Test
    fun aScanBeforeTheListIsStoredWithTheNextTest(): Unit = runBlocking {
        var shown = emptyList<PurifierSensor>()
        val test = FlowTestController(setup(), { shown }, duration = 50.milliseconds, codes = StoredSensorCodes(codes, "p1") { null })
        test.connect(label)
        assertNull(storage.value)
        shown = listed
        test.run()
        assertEquals(label, stored())
    }

    @Test
    fun aListWithAnotherSensorLeadsToTheScan(): Unit = runBlocking {
        var shown = emptyList<PurifierSensor>()
        val test = FlowTestController(setup(), { shown }, duration = 50.milliseconds, codes = StoredSensorCodes(codes, "p1") { null })
        test.connect(label)
        shown = listOf(PurifierSensor("d2", "A1B2C3000001"))
        test.run()
        assertIs<FlowTestState.Failed>(test.state)
        // `다시 시도` scans when there is no label.
        assertNull(test.label)
        assertNull(storage.value)
    }

    @Test
    fun aStoredCodeNeedsNoScan(): Unit = runBlocking {
        codes.save(label, "p1", listed.map { it.bluetoothName })
        // The screen still shows an older list.
        val test = flowTest(shown = listOf(PurifierSensor("d0", "A1B2C3000001")))
        assertEquals(FlowTestState.LookingUp, test.state)
        test.open()
        assertEquals(FlowTestState.Ready, test.state)
        assertEquals(label, test.label)
        assertTrue(test.canChooseSensor)
        test.chooseOtherSensor()
        assertEquals(FlowTestState.NeedsSensor, test.state)
        assertEquals(label, stored())
    }

    @Test
    fun aRefusedCodeIsDeletedAndTheUserScans(): Unit = runBlocking {
        codes.save(label, "p1", listed.map { it.bluetoothName })
        val test = flowTest(link = { sensor(pop = "99999999") })
        test.open()
        assertEquals(FlowTestState.NeedsSensor, test.state)
        assertEquals(STORED_CODE_REFUSED_MESSAGE, test.scanReason)
        assertNull(storage.value)
    }

    @Test
    fun anUnreachableSensorKeepsItsCode(): Unit = runBlocking {
        codes.save(label, "p1", listed.map { it.bluetoothName })
        for (link in listOf<() -> SensorLink>(
            { throw SensorNotFoundException(label.name) },
            { sensor(dropsHandshake = true) },
        )) {
            val test = flowTest(link = link)
            test.open()
            assertIs<FlowTestState.Failed>(test.state)
            assertTrue(test.canChooseSensor)
            assertEquals(label, stored())
        }
    }

    @Test
    fun theCodeOfAnotherSensorIsNotUsed(): Unit = runBlocking {
        codes.save(label, "p1", listed.map { it.bluetoothName })
        val replaced = listOf(PurifierSensor("d2", "A1B2C3000001"))
        for (now in listOf(replaced, replaced + listed, listed + replaced)) {
            val test = flowTest(now, link = { error("connected") })
            test.open()
            assertEquals(FlowTestState.NeedsSensor, test.state)
            assertNull(test.scanReason)
        }
    }

    @Test
    fun withoutAnAnswerOfTheServerTheUserScans(): Unit = runBlocking {
        codes.save(label, "p1", listed.map { it.bluetoothName })
        val test = flowTest(now = null, shown = listed)
        test.open()
        assertEquals(FlowTestState.NeedsSensor, test.state)
        assertEquals(SENSOR_UNCONFIRMED_MESSAGE, test.scanReason)
        assertEquals(label, stored())
    }

    @Test
    fun theUserCanScanDuringTheLookup(): Unit = runBlocking {
        codes.save(label, "p1", listed.map { it.bluetoothName })
        val asked = CompletableDeferred<Unit>()
        val test = FlowTestController(
            setup(), { listed },
            codes = StoredSensorCodes(codes, "p1") { asked.complete(Unit); CompletableDeferred<Nothing>().await() },
        )
        val lookup = launch { test.open() }
        withTimeout(5_000) { asked.await() }
        assertTrue(test.canChooseSensor)
        lookup.cancelAndJoin()
        test.chooseOtherSensor()
        assertEquals(FlowTestState.NeedsSensor, test.state)
    }

    @Test
    fun theWizardStoresTheCodeOfARegisteredSensorAtTheConnect(): Unit = runBlocking {
        val purifier = purifier()
        assertFailsWith<SensorCodeRefusedException> { setup { sensor(pop = "99999999") }.connect(label, purifier, codes) {} }
        assertNull(storage.value)
        setup().connect(label, purifier, codes) {}
        assertEquals(label, stored())

        // Another sensor is not registered yet.
        setup { sensor(pop = other.pop) }.connect(other, purifier, codes) {}
        assertFalse(other.pop in storage.value!!)

        assertFailsWith<SensorCodeRefusedException> { setup { sensor(pop = "99999999") }.connect(label, purifier, codes) {} }
        assertNull(storage.value)
    }

    @Test
    fun aRegistrationStoresTheCodeAndDeletesTheReplacedOne(): Unit = runBlocking {
        codes.save(other, "p1", listOf(other.name))
        val server = FakeServer()
        val registration = PurifierSetup(server.api, registrationTimeout = 20.milliseconds, pollInterval = 1.milliseconds)
        val claim = CreateClaimResponse("c1", "A".repeat(32))
        val earlier = listOf(PurifierSensor("d2", "A1B2C3000001"))

        // Not registered in time: both can be the sensor of the purifier.
        server.on("GET /v1/devices/claims/c1", Answer(200, """{"claim_id":"c1","status":"pending"}"""))
        assertFailsWith<SensorRegistrationException> { registration.registerSensor(setup(), label, claim, "p1", earlier, codes) }
        assertEquals(other, codes.find("p1", listOf(other.name)))
        assertEquals(label, codes.find("p1", listOf(label.name, other.name)))

        server.on("GET /v1/devices/claims/c1", Answer(200, """{"claim_id":"c1","status":"registered"}"""))
        registration.registerSensor(setup(), label, claim, "p1", earlier, codes)
        assertFalse(other.pop in storage.value!!)
        assertEquals(label, codes.find("p1", listOf(label.name, other.name)))
    }

    @Test
    fun noCodeIsInAText() {
        assertFalse(label.pop in label.toString())
        assertFalse(label.pop in SettingsDraft().accept(SensorRequest.Connect(label)).toString())
    }

    @Test
    fun onlyAnAnswerOfThisReadTellsTheSensors(): Unit = runBlocking {
        val server = server()
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        assertEquals(listed, session.readSensors("p1"))
        assertEquals(emptyList(), session.readSensors("p2"))
        server.offline = true
        assertNull(session.readSensors("p1"))
    }

    private suspend fun purifier() = PurifierServer(server().api).load().single()

    private fun server() = FakeServer().apply {
        on("GET /v1/purifiers", Answer(200, PURIFIER))
        on("GET /v1/purifiers/p1/usage", Answer(200, """{"purifier_id":"p1","total_ml":0,"today_ml":0,"daily_avg_ml":0,"recent_daily":[],"last_seen_at":null,"filters":[]}"""))
        on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"))
    }

    private companion object {
        val USAGE = SensorUsage(flags = 3, unsentRecords = 0, onMillisTotal = 0, volumeMlTotal = 0, lastEventAt = 0, flowMlPerMinute = 1_500)
        const val PURIFIER = """[{"id":"p1","nickname":null,"model_code":"A-1","catalog_model_id":null,"filtration_type":"direct",
 "management_type":"self","prv_pressure_ckgf_cm2":null,"household_size":null,"address":null,"installed_on":"2026-12-01",
 "filters":[],"devices":[{"id":"d1","mac":"A1B2C3E0EFF4"}],"created_at":1797300000}]"""
    }
}
