package com.senplo.plocare.ui.settings

import com.senplo.plocare.sensor.FakeIdentify
import com.senplo.plocare.sensor.FakeSensor
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorSetupSession
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes

class SensorIdentifierTest {
    private val label = SensorLabel("SENPLO_E0EFF4", "abcd1234")
    private val opened = mutableListOf<FakeSensor>()

    private fun session(vararg sensors: FakeSensor) = SensorSetupSession { _, onFound ->
        onFound()
        sensors[opened.size].also { opened += it }
    }

    @Test
    fun blinksForTenSecondsAndReturnsToIdle(): Unit = runBlocking {
        val sensor = FakeSensor("abcd1234")
        val identifier = SensorIdentifier(session(sensor), blinkTime = 100.milliseconds)
        assertEquals(IdentifyState.Idle, identifier.state)
        val blink = launch { identifier.blink(label) }
        withTimeout(5_000) { while (identifier.state != IdentifyState.Blinking) yield() }
        assertEquals(listOf(10), sensor.identifySeconds)
        blink.join()
        assertEquals(IdentifyState.Idle, identifier.state)
    }

    @Test
    fun oldFirmwareGetsTheUpdateMessageAndTheSetupGoesOn(): Unit = runBlocking {
        val sensor = FakeSensor("abcd1234", identify = null)
        val setup = session(sensor)
        val identifier = SensorIdentifier(setup)
        identifier.blink(label)
        assertTrue("펌웨어" in assertIs<IdentifyState.Failed>(identifier.state).message)
        assertTrue(setup.writeModel(label, "A-IN900"))
        assertEquals(1, opened.size)
    }

    @Test
    fun lostLinkFailsAndTheNextRequestConnectsAgain(): Unit = runBlocking {
        val setup = session(FakeSensor("abcd1234", identify = FakeIdentify.DROPS_LINK), FakeSensor("abcd1234"))
        val identifier = SensorIdentifier(setup, blinkTime = 1.milliseconds)
        identifier.blink(label)
        assertTrue(assertIs<IdentifyState.Failed>(identifier.state).message.isNotBlank())
        identifier.blink(label)
        assertEquals(IdentifyState.Idle, identifier.state)
        assertEquals(2, opened.size)
        assertTrue(setup.writeModel(label, "A-IN900"))
    }

    @Test
    fun cancellingTheBlinkLetsTheNextRequestRun(): Unit = runBlocking {
        val setup = session(FakeSensor("abcd1234"))
        val identifier = SensorIdentifier(setup, blinkTime = 5.minutes)
        val blink = launch { identifier.blink(label) }
        withTimeout(5_000) { while (identifier.state != IdentifyState.Blinking) yield() }
        blink.cancelAndJoin()
        assertEquals(IdentifyState.Idle, identifier.state)
        assertTrue(setup.writeModel(label, "A-IN900"))
        assertEquals(1, opened.size)
    }
}
