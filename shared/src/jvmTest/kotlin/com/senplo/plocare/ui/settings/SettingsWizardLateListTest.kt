package com.senplo.plocare.ui.settings

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.SavedStateHandle
import com.senplo.plocare.domain.filter.ManagementType
import com.senplo.plocare.navigation.NEW_PURIFIER_ID
import com.senplo.plocare.navigation.loadedDevice
import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.network.PurifierServer
import com.senplo.plocare.network.PurifierSetup
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.ui.consumer.ConsumerDeviceSession
import com.senplo.plocare.ui.consumer.DeviceLoadState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

/** Android restored the wizard without the main screen, so the purifier list arrives while the wizard is open. */
class SettingsWizardLateListTest {
    private val connect = SensorRequest.Connect(SensorLabel("SENPLO_E0EFF4", "abcd1234"))

    private class Fixture(scope: CoroutineScope, private val deviceId: String = "p1") {
        val listArrives = Job()
        val server = FakeServer().apply {
            on("GET /v1/purifiers", Answer(200, PURIFIERS))
            on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
            on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"))
            on("GET /v1/catalog/models", Answer(200, CATALOG))
            on("PATCH /v1/purifiers/p1", Answer(200, PURIFIERS.trim('[', ']')))
        }
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        val catalog = session.catalog!!
        val setup = PurifierSetup(server.api)
        lateinit var state: MutableState<SettingsDraft>
        var awaits = true
        private val host = ComposeHost(scope)

        /** The catalog is there first unless [catalogLoaded] is false. */
        suspend fun restore(catalogLoaded: Boolean = true, retryAfter: Duration = 20.milliseconds) {
            if (catalogLoaded) catalog.load()
            server.gate = listArrives
            host.setContent {
                val device = session.loadedDevice(deviceId, retryAfter)
                state = rememberSettingsDraft(serverSettingsDraft(device), device, catalog, retryAfter)
                awaits = state.value.awaitsPurifier(deviceId, device, session.loadState.collectAsState().value)
            }
            until { ::state.isInitialized }
        }

        suspend fun receiveList() {
            listArrives.complete()
            until { session.devices.value.isNotEmpty() }
            delay(50)
        }

        suspend fun failBoth() {
            server.offline = true
            listArrives.complete()
            until { session.loadState.value is DeviceLoadState.Failed && catalog.state.value is ModelCatalogStore.State.Failed }
            server.offline = false
        }

        suspend fun savedBody(draft: SettingsDraft): String {
            setup.save("p1", assertNotNull(draft.setupInput("주방")))
            return server.bodies["PATCH /v1/purifiers/p1"].orEmpty()
        }

        fun close() = host.close()
    }

    private fun withFixture(
        deviceId: String = "p1",
        catalogLoaded: Boolean = true,
        retryAfter: Duration = 20.milliseconds,
        block: suspend CoroutineScope.(Fixture) -> Unit,
    ): Unit = runBlocking {
        val fixture = Fixture(this, deviceId)
        try {
            fixture.restore(catalogLoaded, retryAfter)
            block(fixture)
        } finally {
            fixture.close()
        }
    }

    @Test
    fun lateListBringsTheRegisteredPurifierAndKeepsTheChosenPressure() = withFixture { fixture ->
        fixture.state.value = fixture.state.value.copy(pressure = PressureOption.KGF_3_0)
        fixture.receiveList()

        val draft = fixture.state.value
        assertEquals("p1", draft.purifier?.id)
        assertEquals("정수기 A", draft.knownModel?.modelName)
        assertEquals(ManagementType.SELF, draft.management)
        assertEquals(PressureOption.KGF_3_0, draft.pressure)
        assertFalse(draft.asksLastReplacement)
        assertTrue(draft.isComplete())
    }

    @Test
    fun anotherModelIsRefusedAfterTheLateList() = withFixture { fixture ->
        fixture.receiveList()
        val models = (fixture.catalog.state.value as ModelCatalogStore.State.Ready).models
        val other = manualModelRequest(catalogModelChoice(models.single { it.modelCode == "B-2" }))
        assertTrue(fixture.state.value.isOtherModel(other))
    }

    @Test
    fun changedManagementTypeSendsTheNewCyclesAfterTheLateList() = withFixture { fixture ->
        fixture.receiveList()
        // What the wizard does up to step 4: sensor, model, management type.
        val draft = fixture.state.value.accept(connect)
            .accept(assertNotNull(fixture.state.value.plannedModel))
            .copy(management = ManagementType.VISIT_4M)
        val body = fixture.savedBody(draft)
        assertTrue(NEW_CYCLES in body, body)
        assertFalse("POST /v1/purifiers" in fixture.server.calls)
    }

    @Test
    fun sensorStepsWaitForTheListAlsoAfterAFailure() = withFixture { fixture ->
        assertTrue(fixture.awaits)
        fixture.server.offline = true
        fixture.listArrives.complete()
        until { fixture.session.loadState.value is DeviceLoadState.Failed }
        delay(50)
        assertTrue(fixture.awaits)

        fixture.server.offline = false
        until { !fixture.awaits }
        assertEquals("p1", fixture.state.value.purifier?.id)
    }

    /** Android can restore the nearby sensor sheet of step 2 over step 1. */
    @Test
    fun lateListKeepsASensorThatIsAlreadyConnected() = withFixture { fixture ->
        fixture.state.value = fixture.state.value.accept(connect)
        fixture.receiveList()

        val draft = fixture.state.value
        assertEquals(connect.label, draft.sensorLabel())
        assertNull(draft.model)
        assertFalse(draft.registered)
        assertEquals("A-1", draft.plannedModel?.code)
    }

    @Test
    fun catalogIsReadAgainAfterAnOfflineRestore() = withFixture(catalogLoaded = false) { fixture ->
        fixture.failBoth()
        until { fixture.state.value.knownModel?.catalog != null }
        assertEquals("p1", fixture.state.value.purifier?.id)
    }

    @Test
    fun manualRetryReadsThePurifierAndTheCatalog() = withFixture(catalogLoaded = false, retryAfter = 1.hours) { fixture ->
        fixture.failBoth()
        retrySetupData(fixture.session::refresh, fixture.catalog)
        until { fixture.state.value.knownModel?.catalog != null }
        assertEquals("p1", fixture.state.value.purifier?.id)
    }

    @Test
    fun acceptedModelGetsItsCatalogEntryInEitherOrder() {
        for (acceptedFirst in listOf(true, false)) withFixture(catalogLoaded = false, retryAfter = 1.hours) { fixture ->
            fixture.server.on("GET /v1/catalog/models", Answer(503), Answer(200, CATALOG))
            fixture.receiveList()
            fixture.state.value = fixture.state.value.accept(connect)
            // The wizard sends this request before the catalog is there.
            val sent = assertNotNull(fixture.state.value.plannedModel)
            assertNull(sent.choice.catalog)

            if (acceptedFirst) fixture.state.value = fixture.state.value.accept(sent)
            fixture.catalog.load()
            until { fixture.state.value.plannedModel?.choice?.catalog != null }
            if (!acceptedFirst) fixture.state.value = fixture.state.value.accept(sent)

            val body = fixture.savedBody(fixture.state.value.copy(management = ManagementType.VISIT_4M))
            assertTrue(NEW_CYCLES in body, "acceptedFirst=$acceptedFirst $body")
        }
    }

    @Test
    fun aNewPurifierReadsNoList() = withFixture(NEW_PURIFIER_ID) { fixture ->
        fixture.listArrives.complete()
        delay(100)
        assertFalse(fixture.awaits)
        assertFalse("GET /v1/purifiers" in fixture.server.calls)
    }

    @Test
    fun aRemovedPurifierDoesNotWait() {
        withFixture("removed") { fixture ->
            fixture.receiveList()
            assertFalse(fixture.awaits)
            assertNull(fixture.state.value.purifier)
        }
    }
}

private const val NEW_CYCLES = """"filters":[{"id":"f1","cycle_months":4}]"""

private const val PURIFIERS = """[{"id":"p1","nickname":"주방","model_code":"A-1","catalog_model_id":"a",
 "filtration_type":"direct","management_type":"self","prv_pressure_ckgf_cm2":200,"household_size":null,"address":null,
 "installed_on":"2026-12-01","filters":[{"id":"f1","stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":6,
 "rated_capacity_ml":null,"baseline_ml":0,"installed_on":"2026-12-01"}],"devices":[{"id":"d1","mac":"A1B2C3E0EFF4"}],
 "created_at":1797300000}]"""

private const val USAGE = """{"purifier_id":"p1","total_ml":12500,"today_ml":500,"daily_avg_ml":2500,"recent_daily":[],
 "last_seen_at":1797399000,"filters":[]}"""

private const val CATALOG = """[
 {"id":"a","maker_group":"major","maker_name":"제조사","model_name":"정수기 A","model_code":"A-1","variant_codes":[],
  "filtration_type":"direct","presets":[
   {"management_type":"self","filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":6,"rated_capacity_ml":null}]},
   {"management_type":"visit_4m","filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":4,"rated_capacity_ml":null}]}]},
 {"id":"b","maker_group":"major","maker_name":"제조사","model_name":"정수기 B","model_code":"B-2","variant_codes":[],
  "filtration_type":"direct","presets":[
   {"management_type":"self","filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":6,"rated_capacity_ml":null}]},
   {"management_type":"visit_4m","filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":4,"rated_capacity_ml":null}]}]}]"""
