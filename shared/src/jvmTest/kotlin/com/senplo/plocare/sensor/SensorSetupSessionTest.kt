package com.senplo.plocare.sensor

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SensorSetupSessionTest {
    private val label = SensorLabel("SENPLO_E0EFF4", "abcd1234")

    private class Links(private val make: () -> FakeSensor) {
        val opened = mutableListOf<FakeSensor>()

        suspend fun connect(name: String, onFound: () -> Unit = {}): SensorLink {
            check(name == "SENPLO_E0EFF4")
            onFound()
            return make().also { opened += it }
        }
    }

    @Test
    fun setupRunsModelAndWifiOnOneLinkThenClosesIt(): Unit = runBlocking {
        val links = Links { FakeSensor("abcd1234", wifiStates = listOf(2, 1, 0)) }
        val setup = SensorSetupSession(links::connect)
        setup.connect(label)
        assertTrue(setup.writeModel(label, "A-IN900"))
        setup.provisionWifi(label, "Home", "secret", pollInterval = POLL)

        val sensor = links.opened.single()
        assertEquals("A-IN900", sensor.model)
        assertEquals("Home" to "secret", sensor.wifiConfig)
        assertEquals(0, sensor.wifiResets)
        // After Wi-Fi success the sensor restarts BLE on disconnect, so the link is closed.
        assertTrue(sensor.closed)

        // A later request reconnects with the stored label.
        assertTrue(setup.writeModel(label, "B-200"))
        assertEquals(2, links.opened.size)
        assertEquals("B-200", links.opened.last().model)
        setup.close()
        assertTrue(links.opened.last().closed)
    }

    @Test
    fun wrongWifiPasswordResetsTheSensorAndKeepsTheSession(): Unit = runBlocking {
        val links = Links { FakeSensor("abcd1234", wifiStates = listOf(1, 3), failReason = 0) }
        val setup = SensorSetupSession(links::connect)
        setup.connect(label)
        val error = assertFailsWith<WifiSetupException> { setup.provisionWifi(label, "Home", "wrong", pollInterval = POLL) }
        assertEquals(WifiFailure.AUTH, error.reason)
        val sensor = links.opened.single()
        assertEquals(1, sensor.wifiResets)
        assertTrue(!sensor.closed)
        // The same session can send the model afterwards.
        assertTrue(setup.writeModel(label, "A-IN900"))
        assertEquals(1, links.opened.size)
    }

    @Test
    fun wifiTimeoutResetsTheSensor(): Unit = runBlocking {
        val links = Links { FakeSensor("abcd1234", wifiStates = listOf(1)) }
        val client = SensorClient(links.connect("SENPLO_E0EFF4"))
        client.startSession("abcd1234")
        val error = assertFailsWith<WifiSetupException> {
            client.provisionWifi("Home", "pw", timeout = kotlin.time.Duration.parse("50ms"), pollInterval = POLL)
        }
        assertEquals(WifiFailure.TIMEOUT, error.reason)
        assertEquals(1, links.opened.single().wifiResets)
    }

    @Test
    fun refusedCredentialsAreSentAgainUntilTheSensorTakesThem(): Unit = runBlocking {
        val reconnecting = FakeSensor("abcd1234", refusedApplies = 5)
        SensorClient(reconnecting).apply { startSession("abcd1234") }
            .provisionWifi("Home", "pw", pollInterval = POLL, applyRetryInterval = POLL)
        // The sensor drops refused credentials, so each apply follows a new write.
        assertEquals(6 to 6, reconnecting.configWrites to reconnecting.applies)
        assertEquals("Home" to "pw", reconnecting.wifiConfig)

        val refusing = FakeSensor("abcd1234", refusedApplies = Int.MAX_VALUE)
        val client = SensorClient(refusing).apply { startSession("abcd1234") }
        assertFailsWith<SensorException> {
            client.provisionWifi("Home", "pw", pollInterval = POLL, applyRetryInterval = POLL)
        }
        assertEquals(6, refusing.applies)
        // The session stays usable for another attempt.
        assertTrue(client.writeModel("A-IN900"))
    }

    @Test
    fun wrongPopAndOldFirmwareCloseTheLink(): Unit = runBlocking {
        val wrongPop = Links { FakeSensor("99999999") }
        assertFailsWith<SensorCodeRefusedException> { SensorSetupSession(wrongPop::connect).connect(label) }
        assertTrue(wrongPop.opened.single().closed)

        val oldFirmware = Links { FakeSensor("abcd1234", protoVer = """{"prov":{"ver":"v1.1","sec_ver":1}}""") }
        assertFailsWith<UnsupportedSensorException> { SensorSetupSession(oldFirmware::connect).connect(label) }
        assertTrue(oldFirmware.opened.single().closed)
    }

    @Test
    fun aLinkLostInTheHandshakeIsNoRefusedCode(): Unit = runBlocking {
        val lost = Links { FakeSensor("abcd1234", dropsHandshake = true) }
        val error = assertFailsWith<SensorSessionException> { SensorSetupSession(lost::connect).connect(label) }
        assertFalse(error is SensorCodeRefusedException)
    }

    @Test
    fun cancellingASearchLetsAnotherLabelConnect(): Unit = runBlocking {
        val links = Links { FakeSensor("abcd1234") }
        val searching = CompletableDeferred<Unit>()
        val setup = SensorSetupSession { name, onFound ->
            if (name == "SENPLO_ABSENT") {
                searching.complete(Unit)
                awaitCancellation()
            }
            links.connect(name, onFound)
        }
        val absent = launch { setup.connect(SensorLabel("SENPLO_ABSENT", "11112222")) }
        searching.await()
        absent.cancel()

        var found = false
        setup.connect(label) { found = true }
        assertTrue(found)
        assertTrue(setup.writeModel(label, "A-IN900"))
        assertEquals(1, links.opened.size)
        setup.close()
    }

    @Test
    fun claimTokenGoesOverTheWifiLinkAndClosesIt(): Unit = runBlocking {
        val token = "A".repeat(32)
        val links = Links { FakeSensor("abcd1234") }
        val setup = SensorSetupSession(links::connect)
        setup.connect(label)
        setup.provisionWifi(label, "Home", "secret", pollInterval = POLL, keepOpen = true)
        assertTrue(!links.opened.single().closed)
        setup.writeClaim(label, token)
        assertEquals(token, links.opened.single().claimToken)
        assertTrue(links.opened.single().closed)

        val old = Links { FakeSensor("abcd1234", supportsClaim = false) }
        assertFailsWith<UnsupportedSensorException> { SensorSetupSession(old::connect).writeClaim(label, token) }
        assertTrue(old.opened.single().closed)
    }

    private companion object {
        val POLL = kotlin.time.Duration.parse("1ms")
    }
}
