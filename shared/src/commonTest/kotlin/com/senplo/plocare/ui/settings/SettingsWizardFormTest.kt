package com.senplo.plocare.ui.settings

import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.ManagementType
import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.navigation.Route
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorNotFoundException
import com.senplo.plocare.sensor.SensorSessionException
import com.senplo.plocare.sensor.WifiFailure
import com.senplo.plocare.sensor.WifiSetupException
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class SettingsWizardFormTest {
    private val LABEL = """{"ver":"v1","name":"SENPLO_E0EFF4","pop":"abcd1234","transport":"ble"}"""

    @Test
    fun consumerSettingsRouteNeverCarriesPartnerContext() {
        val route = Route.DeviceSettings.consumer("device-kitchen")
        assertEquals(Route.DeviceSettings.CONSUMER_SETTINGS_AUDIENCE, route.audience)
        assertEquals("", route.customerId)
        assertFalse(route.isPartnerContext)
    }

    @Test
    fun partnerSettingsRouteKeepsCustomerId() {
        val route = Route.DeviceSettings.partner("C-1024", "device-c-2048", "아차산 정수기")
        assertEquals("C-1024", route.customerId)
        assertEquals("device-c-2048", route.deviceId)
        assertEquals("아차산 정수기", route.deviceNickname)
        assertTrue(route.isPartnerContext)
    }

    @Test
    fun wizardHasFourStepsInFigmaOrder() {
        assertEquals(
            listOf("정수기 설정", "센서 연결", "정수기 연결", "통신 연결"),
            SettingsStep.entries.map { it.title },
        )
        val last = SettingsDraft(step = SettingsStep.NETWORK)
        assertEquals(SettingsStep.NETWORK, last.advance().step)
        assertEquals(SettingsStep.PURIFIER, SettingsDraft().back().step)
    }

    @Test
    fun eachScanStepNeedsTheSensorToAcceptItsValue() {
        assertTrue(SettingsDraft().canAdvance())

        val sensorStep = SettingsDraft(step = SettingsStep.SENSOR)
        assertFalse(sensorStep.canAdvance())
        val connect = assertIs<SensorRequest.Connect>(parseScan(ScanTarget.SENSOR, LABEL))
        assertEquals(SensorLabel("SENPLO_E0EFF4", "abcd1234"), connect.label)
        assertFalse(sensorStep.hasAccepted(connect))
        val sensor = sensorStep.accept(connect)
        assertEquals("SENPLO_E0EFF4", sensor.sensorCode)
        assertEquals(connect.label, sensor.sensorLabel())
        assertTrue(sensor.hasAccepted(connect))
        assertTrue(sensor.canAdvance())

        val modelStep = sensor.advance()
        assertFalse(modelStep.canAdvance())
        val model = assertIs<SensorRequest.Model>(parseScan(ScanTarget.MODEL, " CHP-7300R "))
        assertEquals(SensorRequest.Model("CHP-7300R", sampleModelChoice, scanned = true), model)
        val modelSet = modelStep.accept(model)
        assertEquals("CHP-7300R", modelSet.scannedModelCode)
        assertEquals(sampleModelChoice, modelSet.model)
        assertTrue(modelSet.canAdvance())

        val networkStep = modelSet.advance()
        assertFalse(networkStep.canAdvance())
        val wifi = assertIs<SensorRequest.Wifi>(parseScan(ScanTarget.WIFI, "WIFI:T:WPA;S:PloCare_5G;P:secret123;;"))
        val wifiSet = networkStep.accept(wifi)
        assertEquals("PloCare_5G", wifiSet.wifiSsid)
        assertEquals("secret123", wifiSet.wifiPassword)
        assertTrue(wifiSet.canAdvance())
        assertTrue(wifiSet.isComplete())
    }

    @Test
    fun manualModelStoresTheModelName() {
        val request = manualModelRequest()
        assertEquals("A-IN900", request.code)
        assertFalse(request.scanned)
        val draft = SettingsDraft(scannedModelCode = "OLD").accept(request)
        assertEquals(sampleModelChoice, draft.model)
        assertNull(draft.scannedModelCode)
        assertTrue(draft.hasAccepted(request))
    }

    @Test
    fun anotherSensorDropsEarlierModelAndWifi() {
        val done = SettingsDraft(
            sensorCode = "SENPLO_E0EFF4",
            sensorPop = "abcd1234",
            scannedModelCode = "CHP-7300R",
            model = sampleModelChoice,
            wifiSsid = "Home",
            wifiPassword = "pw",
        )
        val same = done.accept(SensorRequest.Connect(SensorLabel("SENPLO_E0EFF4", "abcd1234")))
        assertEquals(done, same)
        val other = done.accept(SensorRequest.Connect(SensorLabel("SENPLO_000001", "11112222")))
        assertEquals("SENPLO_000001", other.sensorCode)
        assertNull(other.model)
        assertEquals("", other.wifiSsid)
        assertFalse(other.isComplete())
    }

    @Test
    fun failedConnectToAnotherSensorDropsTheEarlierSensor() {
        val done = SettingsDraft(
            step = SettingsStep.SENSOR,
            sensorCode = "SENPLO_E0EFF4",
            sensorPop = "abcd1234",
            model = sampleModelChoice,
            wifiSsid = "Home",
            wifiPassword = "pw",
        )
        val other = done.reject(SensorRequest.Connect(SensorLabel("SENPLO_000001", "11112222")))
        assertNull(other.sensorCode)
        assertNull(other.model)
        assertEquals("", other.wifiSsid)
        assertFalse(other.canAdvance())
        // A failed reconnect to the same sensor keeps its values.
        assertEquals(done, done.reject(SensorRequest.Connect(SensorLabel("SENPLO_E0EFF4", "abcd1234"))))
    }

    @Test
    fun failedWifiSetupForgetsTheEarlierNetwork() {
        val done = SettingsDraft(sensorCode = "SENPLO_E0EFF4", sensorPop = "abcd1234", model = sampleModelChoice, wifiSsid = "Home", wifiPassword = "right")
        val wrong = SensorRequest.Wifi("Home", "wrong")
        val failed = done.reject(wrong)
        assertEquals("", failed.wifiSsid)
        assertFalse(failed.isComplete())
        // The correct QR must be sent again instead of being ignored as already accepted.
        assertFalse(failed.hasAccepted(SensorRequest.Wifi("Home", "right")))
        assertEquals(done, done.reject(manualModelRequest()))
    }

    @Test
    fun unusableScanTextIsIgnored() {
        assertNull(parseScan(ScanTarget.SENSOR, "   "))
        assertNull(parseScan(ScanTarget.SENSOR, "A12"))
        assertNull(parseScan(ScanTarget.MODEL, ""))
        assertNull(parseScan(ScanTarget.MODEL, "X".repeat(33)))
        assertNull(parseScan(ScanTarget.WIFI, "https://example.com"))
    }

    @Test
    fun severalCodesInViewSendOnlyTheNearestMatchingOne() {
        val wifiQr = "WIFI:T:WPA;S:Home;P:secret123;;"
        val otherLabel = LABEL.replace("SENPLO_E0EFF4", "SENPLO_A1B2C3")
        // A nearer code of the wrong kind is skipped instead of hiding the sensor label.
        val connect = assertIs<SensorRequest.Connect>(parseFirstScan(ScanTarget.SENSOR, listOf(wifiQr, LABEL)))
        assertEquals("SENPLO_E0EFF4", connect.label.name)
        // Two sensor labels: the nearest one wins.
        assertEquals("SENPLO_A1B2C3", assertIs<SensorRequest.Connect>(parseFirstScan(ScanTarget.SENSOR, listOf(otherLabel, LABEL))).label.name)
        assertIs<SensorRequest.Wifi>(parseFirstScan(ScanTarget.WIFI, listOf(LABEL, wifiQr)))
        assertNull(parseFirstScan(ScanTarget.WIFI, listOf(LABEL)))
        assertNull(parseFirstScan(ScanTarget.SENSOR, emptyList()))
    }

    @Test
    fun failuresHaveKoreanMessages() {
        assertTrue("비밀번호" in WifiSetupException(WifiFailure.AUTH).sensorFailureMessage())
        assertTrue("찾지 못했어요" in SensorNotFoundException("SENPLO_E0EFF4").sensorFailureMessage())
        assertTrue("라벨 QR" in SensorSessionException("PoP mismatch").sensorFailureMessage())
        assertTrue("다시 시도" in IllegalStateException("x").sensorFailureMessage())
    }

    @Test
    fun summaryShowsUnknownUntilModelIsSet() {
        assertTrue(SettingsDraft().modelSummaryRows().all { it.second == UNKNOWN_VALUE })
        assertEquals(
            listOf("제조사 구분" to "대기업", "제조사" to "제조사 A", "모델명" to "A-IN900", "필터 구성" to "4개"),
            SettingsDraft(model = sampleModelChoice).modelSummaryRows(),
        )
        assertEquals("제조사 A• A-IN900 으로 인식했어요", sampleModelChoice.recognizedHeadline())
        assertEquals("필터 4개 구성이 자동으로 들어갑니다", sampleModelChoice.filterCountLine())
        assertEquals(
            listOf("1단 세디먼트", "2단 프리카본", "3단 포스트카본", "4단 UF 멤브레인"),
            sampleModelChoice.filters.map { it.label },
        )
    }

    @Test
    fun pressureSheetOffersDraftOptionsAndUnknownDefaultsToTwo() {
        assertEquals(
            listOf("1.5 kgf/cm²", "2.0 kgf/cm²", "2.5 kgf/cm²", "3.0 kgf/cm²", "잘 모르겠어요"),
            PressureOption.entries.map { it.label },
        )
        assertEquals(2.0, PressureOption.UNKNOWN.kgf)
        assertEquals("기본값 2.0 kgf/cm²", PressureOption.UNKNOWN.summary)
        assertEquals("2.5 kgf/cm²", PressureOption.KGF_2_5.summary)
        // Pressure is optional: the wizard completes without it.
        assertTrue(SettingsDraft(sensorCode = "SENPLO_E0EFF4", model = sampleModelChoice, wifiSsid = "home").isComplete())
    }

    @Test
    fun nearbyConnectNeedsListedNameAndEightHexCode() {
        val request = assertNotNull(nearbyConnectRequest("SENPLO_E0EFF4", " ABCD1234 "))
        assertEquals(SensorLabel("SENPLO_E0EFF4", "abcd1234"), request.label)
        assertNull(nearbyConnectRequest("SENPLO_E0EFF4", "abcd123"))
        assertNull(nearbyConnectRequest("SENPLO_E0EFF4", "abcd123g"))
        assertNull(nearbyConnectRequest("OTHER_E0EFF4", "abcd1234"))
        // The same sensor and code as a scanned label counts as already accepted.
        val draft = SettingsDraft().accept(assertIs<SensorRequest.Connect>(parseScan(ScanTarget.SENSOR, LABEL)))
        assertTrue(draft.hasAccepted(request))
    }

    @Test
    fun signalCaptionFollowsRssi() {
        assertEquals("신호 강함 • 가까이 있어요", signalCaption(-55))
        assertEquals("신호 보통", signalCaption(-70))
        assertEquals("신호 약함 • 멀리 있어요", signalCaption(-85))
    }

    @Test
    fun manualWifiNeedsNameAndAllowsOpenNetwork() {
        assertEquals(SensorRequest.Wifi("iptime_2G", "pw123456"), manualWifiRequest("iptime_2G", "pw123456"))
        assertEquals(SensorRequest.Wifi("guest", ""), manualWifiRequest("guest", ""))
        assertNull(manualWifiRequest("  ", "pw123456"))
    }

    @Test
    fun serverSetupNeedsManagementTypeAndConfirmedRegistration() {
        val start = serverSettingsDraft(null)
        // The management type waits for the model.
        assertTrue(start.canAdvance())
        assertNull(start.setupInput("주방"))

        val unanswered = start.copy(step = SettingsStep.MODEL, pressure = PressureOption.UNKNOWN)
            .accept(SensorRequest.Connect(SensorLabel("SENPLO_E0EFF4", "abcd1234")))
            .accept(SensorRequest.Model("CHP-7300R", sampleModelChoice, scanned = true))
        assertFalse(unanswered.canAdvance())
        assertNull(unanswered.setupInput("주방"))
        val connected = unanswered.copy(management = ManagementType.VISIT_2M)
        assertTrue(connected.canAdvance())
        val input = assertNotNull(connected.setupInput("주방"))
        assertEquals("CHP-7300R", input.modelCode)
        assertEquals(ManagementType.VISIT_2M, input.managementType)
        assertEquals(2.0, input.pressureKgf)
        assertEquals(4, input.filters?.size)
        assertNull(assertNotNull(connected.setupInput("")).nickname)

        // Only a known day is sent; the server starts the filters today otherwise.
        assertTrue(connected.asksLastReplacement)
        assertNull(input.installedOn)
        assertNull(connected.copy(lastReplacement = LastReplacement.NewPurifier).setupInput("")?.installedOn)
        assertNull(connected.copy(lastReplacement = LastReplacement.Unknown).setupInput("")?.installedOn)
        val october = LocalDate(2026, 10, 3)
        assertEquals(october, connected.copy(lastReplacement = LastReplacement.On(october)).setupInput("")?.installedOn)

        val online = connected.copy(step = SettingsStep.NETWORK).accept(SensorRequest.Wifi("Home", "pw"))
        assertFalse(online.canAdvance())
        assertFalse(online.isComplete())
        val registered = online.accept(SensorRequest.Register)
        assertTrue(registered.canAdvance())
        assertTrue(registered.isComplete())
        // Another network or a failed retry needs a new confirmation.
        assertFalse(registered.accept(SensorRequest.Wifi("Office", "pw")).canAdvance())
        assertFalse(registered.reject(SensorRequest.Register).canAdvance())
        assertEquals("Home", registered.reject(SensorRequest.Register).wifiSsid)
    }

    @Test
    fun lastReplacementEndsTodayAndShowsItsDay() {
        val today = LocalDate(2026, 12, 19)
        val range = lastReplacementRange(today)
        assertEquals(today, range.endInclusive)
        assertEquals(LocalDate(2023, 12, 19), range.start)
        assertEquals("10월 3일", lastReplacementLabel(LastReplacement.On(LocalDate(2026, 10, 3)), today))
        assertEquals("잘 모름 • 오늘부터 계산", lastReplacementLabel(LastReplacement.Unknown, today))
    }

    @Test
    fun registeredPurifierPrefillsTheWizardAndKeepsItsModel() {
        val device = DashboardFixtures.kitchenPurifier(LocalDate(2026, 12, 19), Instant.parse("2026-12-19T03:00:00Z"))
            .copy(managementType = ManagementType.SELF, prvPressureKgf = 2.5, sensors = listOf(PurifierSensor("s1", "84C7BBE0EFF4")))
        val draft = serverSettingsDraft(device)
        assertFalse(draft.asksLastReplacement)
        assertEquals(PressureOption.KGF_2_5, draft.pressure)
        assertEquals(ManagementType.SELF, draft.management)
        assertEquals("A-IN900", draft.model?.modelName)
        assertTrue(draft.isComplete())
        assertFalse(draft.isOtherModel(manualModelRequest()))
        assertTrue(draft.isOtherModel(SensorRequest.Model("CHP-7300R", sampleModelChoice, scanned = true)))
        // A new purifier takes any model.
        assertFalse(serverSettingsDraft(null).isOtherModel(SensorRequest.Model("CHP-7300R", sampleModelChoice, scanned = true)))
        assertNull(serverSettingsDraft(device.copy(prvPressureKgf = null)).pressure)
    }
}
