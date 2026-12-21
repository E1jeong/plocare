package com.senplo.plocare.ui.settings

import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.FiltrationType
import com.senplo.plocare.domain.filter.MakerGroup
import com.senplo.plocare.domain.filter.PurifierModelCatalogEntry
import com.senplo.plocare.navigation.Route
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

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
    fun tankPurifierHidesTheAmountsOfOneDraw() {
        val direct = DashboardFixtures.kitchenPurifier(LocalDate(2026, 9, 10), Instant.parse("2026-09-10T03:00:00Z"))
            .copy(filtrationType = FiltrationType.DIRECT)
        val tank = direct.copy(filtrationType = FiltrationType.TANK)
        fun draft(type: FiltrationType) = SettingsDraft(
            model = PurifierModelChoice(
                MakerGroup.MAJOR,
                "코웨이",
                "탱크형",
                emptyList(),
                catalog = PurifierModelCatalogEntry("m1", MakerGroup.MAJOR, "코웨이", "탱크형", "CHP-5711L", emptyList(), emptyList(), type),
            ),
        )
        assertTrue(flowTestShowsAmount(direct, null))
        assertFalse(flowTestShowsAmount(tank, null))
        // A purifier that the wizard has just registered is not in the repository yet.
        assertFalse(flowTestShowsAmount(null, draft(FiltrationType.TANK)))
        assertTrue(flowTestShowsAmount(null, draft(FiltrationType.DIRECT)))
        // A model that is not in the catalog has no known type and counts as direct.
        assertTrue(flowTestShowsAmount(null, finished))
    }

    @Test
    fun tankTestTextHasNoAmountAndTellsToDrawMore() {
        val detected = flowTestNotice(FlowTestResult.WaterDetected, showsAmount = false).orEmpty()
        assertTrue("감지됐어요" in detected)
        assertFalse(detected.contains(Regex("[0-9]|L")))
        assertTrue("더 받은 뒤" in flowTestNotice(FlowTestResult.NoWater, showsAmount = false).orEmpty())
        assertTrue("관에 붙어" in flowTestNotice(FlowTestResult.NoWater, showsAmount = true).orEmpty())
        assertNull(flowTestNotice(FlowTestResult.Measured(1.2, 1.5), showsAmount = true))
    }

    @Test
    fun calibrationIsBlockedOnATankPurifier() {
        val done = FlowTestState.Done(FlowTestResult.WaterDetected)
        for (state in listOf(FlowTestState.Ready, done)) {
            assertEquals(CalibrationOffer.AVAILABLE, calibrationOffer(state, isRegisteredSensor = true, showsAmount = true))
            assertEquals(CalibrationOffer.BLOCKED, calibrationOffer(state, isRegisteredSensor = true, showsAmount = false))
            assertEquals(CalibrationOffer.HIDDEN, calibrationOffer(state, isRegisteredSensor = false, showsAmount = true))
        }
        assertEquals(CalibrationOffer.HIDDEN, calibrationOffer(FlowTestState.NeedsSensor, isRegisteredSensor = true, showsAmount = false))
    }

    @Test
    fun countersRoundUpToWholeSeconds() {
        assertEquals(60, flowTestSecondsLeft(0))
        assertEquals(60, flowTestSecondsLeft(500))
        assertEquals(30, flowTestSecondsLeft(30_000))
        assertEquals(0, flowTestSecondsLeft(FLOW_TEST_MILLIS))
        assertEquals("0.8", formatOneDecimal(0.75))
        assertEquals("5:00", formatMinutesSeconds(300))
        assertEquals("0:09", formatMinutesSeconds(9))
    }
}
