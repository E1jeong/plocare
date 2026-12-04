package com.senplo.plocare.ui.settings

import com.senplo.plocare.navigation.Route
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FlowTestFormTest {
    private val finished = SettingsDraft(
        step = SettingsStep.NETWORK,
        sensorCode = "S-1",
        model = sampleModelChoice,
        wifiSsid = "home",
    )

    @Test
    fun testIsEnabledOnlyAfterEveryWizardValueIsSet() {
        assertFalse(SettingsDraft().isComplete())
        assertFalse(finished.copy(sensorCode = null).isComplete())
        assertFalse(finished.copy(model = null).isComplete())
        assertFalse(finished.copy(wifiSsid = " ").isComplete())
        assertTrue(finished.isComplete())
    }

    @Test
    fun storeReopensTheFinishedWizardOnStepOne() {
        val key = Route.DeviceSettings.consumer("device-test-store").settingsKey
        assertNull(CompletedSettingsStore.get(key))
        CompletedSettingsStore.save(key, finished)
        assertEquals(finished.copy(step = SettingsStep.PURIFIER), CompletedSettingsStore.get(key))
    }

    @Test
    fun settingsKeySeparatesConsumerAndPartnerTargets() {
        val consumer = Route.DeviceSettings.consumer("device-x").settingsKey
        val partner = Route.DeviceSettings.partner("C-1", "device-x").settingsKey
        assertNotEquals(consumer, partner)
    }

    @Test
    fun sampleRunCountsDownSixtySecondsAndReachesOneMinuteOfFlow() {
        assertEquals(60, flowTestSecondsLeft(0))
        assertEquals(60, flowTestSecondsLeft(500))
        assertEquals(30, flowTestSecondsLeft(30_000))
        assertEquals(0, flowTestSecondsLeft(FLOW_TEST_MILLIS))
        assertEquals("0.0", formatOneDecimal(sampleFlowTestLiters(0)))
        assertEquals("0.8", formatOneDecimal(sampleFlowTestLiters(30_000)))
        assertEquals("1.5", formatOneDecimal(sampleFlowTestLiters(FLOW_TEST_MILLIS)))
        assertEquals("1.5", formatOneDecimal(sampleFlowTestLiters(FLOW_TEST_MILLIS * 2)))
    }
}
