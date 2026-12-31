package com.senplo.plocare.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.lifecycle.SavedStateHandle
import com.russhwolf.settings.MapSettings
import com.senplo.plocare.domain.filter.ManagementType
import com.senplo.plocare.navigation.NEW_PURIFIER_ID
import com.senplo.plocare.navigation.Route
import com.senplo.plocare.navigation.SetupTarget
import com.senplo.plocare.navigation.setupTarget
import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.FakePurifiers
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.network.PurifierServer
import com.senplo.plocare.network.RegistrationStore
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.ui.consumer.ConsumerDeviceSession
import com.senplo.plocare.ui.consumer.DeviceLoadState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDate
import kotlin.coroutines.ContinuationInterceptor
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds

/** The wizard for a new purifier starts again after step 4 registered it (WIZ-03). */
class SettingsWizardRestoreTest {
    private val connect = SensorRequest.Connect(SensorLabel("SENPLO_E0EFF4", "abcd1234"))

    /** [stored] outlives the app; null when the platform keeps no progress. */
    private class Phone(private val scope: CoroutineScope, val stored: MapSettings? = null) {
        /** Of the running app: a new one after the app ended. */
        var registrations = newStore()
            private set
        val server = FakeServer().apply {
            on("GET /v1/purifiers", Answer(200, "[]"))
            on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
            on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"))
            on("GET /v1/catalog/models", Answer(200, CATALOG))
            on("POST /v1/purifiers", Answer(201, purifier("p1")), Answer(201, purifier("p2")))
            on("PATCH /v1/purifiers/p1", Answer(200, purifier("p1")))
        }
        val creations get() = server.calls.count { it == "POST /v1/purifiers" }
        private var saved: Map<String, List<Any?>> = emptyMap()
        private lateinit var registry: SaveableStateRegistry
        private var host: ComposeHost? = null
        private val dispatcher = LateDispatcher(scope)
        var session = newSession()
            private set
        lateinit var target: SetupTarget
        lateinit var state: MutableState<SettingsDraft>
        var awaits = false

        /** Settings target and `awaits` of every composition since the last start of the screen. */
        val frames = mutableListOf<Pair<String, Boolean>>()

        private fun newStore() = stored?.let { RegistrationStore(it) }

        private fun newSession() = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))

        /** The screen sees the next change of [flow] some frames after the coroutine that made it goes on. */
        private fun delayNext(flow: StateFlow<*>) = scope.launch(Dispatchers.Unconfined) {
            flow.drop(1).first()
            dispatcher.delayNext = true
        }

        /** The main screen reads the list and opens a new wizard. */
        suspend fun openWizard() {
            close()
            saved = emptyMap()
            session.refresh()
            show()
        }

        private suspend fun show(retryAfter: Duration = 20.milliseconds) {
            frames.clear()
            registry = SaveableStateRegistry(saved) { true }
            var shown = false
            host = ComposeHost(scope + dispatcher).apply {
                setContent {
                    CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                        target = session.setupTarget(ROUTE, server.api, registrations, retryAfter)
                        state = rememberSettingsDraft(
                            serverSettingsDraft(target.purifier, target.context.modelCode),
                            target.purifier,
                            session.catalog,
                            20.milliseconds,
                        )
                        awaits = state.value.awaitsPurifier(target.context.deviceId, target.purifier, target.load)
                        frames += target.context.deviceId to awaits
                        shown = true
                    }
                }
            }
            until { shown }
        }

        /**
         * What Android keeps when the app goes to the background. It writes the values into a parcel, so later changes
         * are not in it; the registry itself hands out the live states.
         */
        fun background(): Map<String, List<Any?>> = registry.performSave().mapValues { (_, values) ->
            values.map { if (it is MutableState<*>) mutableStateOf(it.value) else it }
        }

        /** [appEnded] is false when only the screen starts again: a rotation, or back from the flow test. */
        suspend fun restore(
            appEnded: Boolean = true,
            retryAfter: Duration = 20.milliseconds,
            from: Map<String, List<Any?>> = background(),
        ) {
            saved = from
            close()
            if (appEnded) {
                session = newSession()
                registrations = newStore()
            }
            show(retryAfter)
        }

        /** A rotation where the screen sees the change of [late] last. */
        suspend fun rotate(late: (ConsumerDeviceSession) -> StateFlow<*>, retryAfter: Duration = 20.milliseconds) {
            saved = registry.performSave()
            close()
            // Lets the closed screen leave the flows, so this collector is told first.
            delay(20)
            val job = delayNext(late(session))
            show(retryAfter)
            job.join()
            delay(100)
        }

        suspend fun ready() {
            until { !awaits && session.catalog!!.state.value is ModelCatalogStore.State.Ready }
            delay(50)
        }

        /** The server part of step 4, as `SettingsWizard` runs it. */
        suspend fun save(): String {
            val existing = target.context.deviceId.takeIf { it != NEW_PURIFIER_ID }
            return target.server.save(existing, assertNotNull(state.value.setupInput(target.context.deviceNickname)))
        }

        fun choose(code: String): SensorRequest.Model {
            val models = (session.catalog!!.state.value as ModelCatalogStore.State.Ready).models
            return manualModelRequest(catalogModelChoice(models.single { it.modelCode == code }))
        }

        fun close() {
            host?.close()
            host = null
        }
    }

    /** Runs [block] without a store for the progress, as on iOS, and with one. */
    private fun withAndWithoutStore(block: suspend CoroutineScope.(MapSettings?) -> Unit) {
        for (stored in listOf(null, MapSettings())) runBlocking { block(stored) }
    }

    private fun afterRegistration(block: suspend CoroutineScope.(Phone) -> Unit) = withAndWithoutStore { stored ->
        val phone = Phone(this, stored)
        try {
            phone.openWizard()
            phone.ready()
            phone.finish("A-1")
            assertEquals("p1", phone.save())
            assertEquals(1, phone.creations)
            phone.server.on("GET /v1/purifiers", Answer(200, "[${purifier("p1")}]"))
            block(phone)
        } finally {
            phone.close()
        }
    }

    /** What the user does up to step 4. */
    private fun Phone.finish(model: String, management: ManagementType = ManagementType.SELF) {
        state.value = state.value.accept(connect).accept(choose(model)).copy(management = management)
    }

    @Test
    fun aRestoredWizardGoesOnWithThePurifierItRegistered() = afterRegistration { phone ->
        phone.restore()
        phone.ready()
        phone.finish("A-1")
        assertEquals("p1", phone.save())
        assertEquals(1, phone.creations)
    }

    @Test
    fun theSameHoldsWhenOnlyTheScreenStartsAgain() = afterRegistration { phone ->
        phone.restore(appEnded = false)
        phone.ready()
        phone.finish("A-1")
        assertEquals("p1", phone.save())
        assertEquals(1, phone.creations)
    }

    @Test
    fun theSensorStepsWaitForTheRegisteredPurifier() {
        for (appEnded in listOf(true, false)) afterRegistration { phone ->
            phone.server.offline = true
            phone.restore(appEnded)
            assertTrue(phone.awaits)
            until { phone.target.load is DeviceLoadState.Failed }
            assertTrue(phone.awaits)

            phone.server.offline = false
            phone.ready()
            assertEquals("p1", phone.state.value.purifier?.id)
        }
    }

    @Test
    fun changedAnswersUpdateTheRegisteredPurifierAndAnotherModelIsRefused() = afterRegistration { phone ->
        phone.restore()
        phone.ready()
        assertTrue(phone.state.value.isOtherModel(phone.choose("B-2")))
        assertFalse(phone.state.value.asksLastReplacement)

        phone.finish("A-1", ManagementType.VISIT_4M)
        assertEquals("p1", phone.save())
        assertEquals(1, phone.creations)
        val body = phone.server.bodies.getValue("PATCH /v1/purifiers/p1")
        assertTrue(""""management_type":"visit_4m"""" in body && """"cycle_months":4""" in body, body)
    }

    /** The server lists only the purifiers of the signed-in account, so another account looks the same. */
    @Test
    fun aDeletedPurifierIsRegisteredAgainAndThatOneIsKept() = afterRegistration { phone ->
        phone.server.on("GET /v1/purifiers", Answer(200, "[]"))
        phone.restore()
        phone.ready()
        assertNull(phone.state.value.fixedModelCode)
        phone.finish("B-2")
        assertEquals("p2", phone.save())
        assertEquals(2, phone.creations)
        assertFalse("PATCH /v1/purifiers/p1" in phone.server.calls)
        assertFalse(phone.server.calls.any { it.startsWith("DELETE") })

        phone.server.on("GET /v1/purifiers", Answer(200, "[${purifier("p2")}]"))
        phone.server.on("GET /v1/purifiers/p2/usage", Answer(200, USAGE))
        phone.server.on("GET /v1/purifiers/p2/replacements", Answer(200, "[]"))
        phone.server.on("PATCH /v1/purifiers/p2", Answer(200, purifier("p2")))
        phone.restore()
        phone.ready()
        phone.finish("A-1")
        assertEquals("p2", phone.save())
        assertEquals(2, phone.creations)
    }

    @Test
    fun aFailedReadAfterARotationNeverOpensTheSensorSteps() = afterRegistration { phone ->
        phone.server.on("GET /v1/purifiers", Answer(503))
        phone.server.calls.clear()
        phone.rotate(late = { it.loadState }, retryAfter = 1.hours)
        assertIs<DeviceLoadState.Failed>(phone.target.load)
        assertEquals(setOf("p1" to true), phone.frames.toSet())
    }

    @Test
    fun aFailedReadIsRepeatedOnlyAfterTheDelay() = afterRegistration { phone ->
        phone.server.on("GET /v1/purifiers", Answer(503))
        phone.server.calls.clear()
        phone.restore(appEnded = false, retryAfter = 1.hours)
        until { phone.target.load is DeviceLoadState.Failed }
        delay(100)
        assertEquals(1, phone.server.calls.count { it == "GET /v1/purifiers" })
    }

    @Test
    fun manualRetryBringsTheRegisteredPurifier() = afterRegistration { phone ->
        phone.server.offline = true
        phone.restore(retryAfter = 1.hours)
        until { phone.target.load is DeviceLoadState.Failed }
        phone.server.offline = false
        retrySetupData(phone.target.retry, phone.session.catalog)
        phone.ready()
        assertEquals("p1", phone.state.value.purifier?.id)
    }

    @Test
    fun aLateListAfterARotationNeverLooksLikeANewPurifier() = afterRegistration { phone ->
        phone.rotate(late = { it.devices })
        phone.ready()
        assertEquals(setOf("p1"), phone.frames.map { it.first }.toSet())
    }

    @Test
    fun aFailedReplacementForgetsTheDeletedPurifier() = afterRegistration { phone ->
        phone.server.on("DELETE /v1/purifiers/p1?if_no_sensor=true", Answer(204))
        phone.server.on("POST /v1/purifiers", Answer(503))
        phone.finish("B-2")
        assertFailsWith<ApiException> { phone.save() }

        phone.server.offline = true
        phone.restore()
        delay(50)
        assertEquals(setOf(NEW_PURIFIER_ID to false), phone.frames.toSet())
    }

    @Test
    fun aPurifierThatIsGoneIsForgottenWithoutARestart() = afterRegistration { phone ->
        val listArrives = Job()
        phone.server.gate = listArrives
        phone.server.on("GET /v1/purifiers", Answer(200, "[]"))
        phone.restore()
        val server = phone.target.server
        val session = phone.session
        val state = phone.state
        state.value = state.value.copy(pressure = PressureOption.KGF_3_0)
        listArrives.complete()
        phone.ready()
        assertSame(server, phone.target.server)
        assertSame(session, phone.session)
        assertSame(state, phone.state)
        assertEquals(PressureOption.KGF_3_0, phone.state.value.pressure)

        phone.server.offline = true
        phone.restore()
        delay(50)
        assertEquals(setOf(NEW_PURIFIER_ID to false), phone.frames.toSet())
    }

    @Test
    fun aWizardThatRegisteredNothingStaysNewAfterARestore() = runBlocking {
        val phone = Phone(this)
        try {
            phone.openWizard()
            phone.restore()
            phone.ready()
            assertEquals(ROUTE, phone.target.context)
            assertEquals("A-1", phone.state.value.plannedModel?.code)
        } finally {
            phone.close()
        }
    }

    /** Step 4 registered model A-1, but the answer did not arrive (WIZ-04). */
    private fun afterLostAnswer(block: suspend CoroutineScope.(Phone, FakePurifiers) -> Unit) =
        withAndWithoutStore { stored -> afterLostAnswer(stored, block) }

    private suspend fun CoroutineScope.afterLostAnswer(
        stored: MapSettings?,
        block: suspend CoroutineScope.(Phone, FakePurifiers) -> Unit,
    ) {
        val phone = Phone(this, stored)
        val purifiers = FakePurifiers(phone.server, CATALOG)
        try {
            phone.openWizard()
            phone.ready()
            phone.finish("A-1")
            phone.server.lostAnswers += "POST /v1/purifiers"
            assertFailsWith<ApiException.Offline> { phone.save() }
            block(phone, purifiers)
        } finally {
            phone.close()
        }
    }

    @Test
    fun aRestoredWizardRepeatsARegistrationWithoutAnAnswer() {
        for (appEnded in listOf(true, false)) afterLostAnswer { phone, purifiers ->
            phone.restore(appEnded)
            phone.ready()
            assertEquals(ROUTE, phone.target.context)
            phone.finish("A-1")
            assertEquals("p1", phone.save())
            assertEquals("p1", purifiers.single.id)

            // From here the saved ID takes over (WIZ-03).
            phone.restore(appEnded)
            phone.ready()
            assertEquals("p1", phone.target.context.deviceId)
            phone.finish("A-1")
            assertEquals("p1", phone.save())
            assertEquals(2, phone.creations)
        }
    }

    @Test
    fun changedAnswersAfterTheRestoreReplaceThatPurifier() = afterLostAnswer { phone, purifiers ->
        phone.restore()
        phone.ready()
        phone.finish("B-2")
        phone.state.value = phone.state.value.copy(lastReplacement = LastReplacement.On(LocalDate(2026, 10, 3)))
        assertEquals("p2", phone.save())
        assertEquals("p2", purifiers.single.id)
        assertEquals("B-2", purifiers.single.modelCode)
        assertEquals(LocalDate(2026, 10, 3), purifiers.single.installedOn)
        assertNotEquals(purifiers.keys[1], purifiers.keys[2])
    }

    @Test
    fun aRestoreAfterALostDeletionRegistersOnePurifierWithANewKey() = afterLostAnswer { phone, purifiers ->
        phone.finish("B-2")
        phone.server.lostAnswers += "DELETE /v1/purifiers/p1?if_no_sensor=true"
        assertFailsWith<ApiException.Offline> { phone.save() }
        assertEquals(emptyList(), purifiers.ids)

        phone.restore()
        phone.ready()
        phone.finish("B-2")
        assertEquals("p2", phone.save())
        assertEquals("B-2", purifiers.single.modelCode)
        assertEquals(2, purifiers.keys.distinct().size)
    }

    private enum class End { DELETION_LOST, ANSWER_LOST, ANSWERED }

    /**
     * The user changes the answers, and the app goes to the background while step 4 waits for [firstCall]. Step 4 goes
     * on there up to [end]; then Android ends the app and restores the screen as it was when the background began.
     */
    private suspend fun CoroutineScope.endInTheBackground(phone: Phone, firstCall: String, end: End) {
        phone.finish("B-2")
        val held = phone.server.holdNext(firstCall)
        val step = launch { runCatching { phone.save() } }
        held.arrived.await()
        val saved = phone.background()
        val deletion = if (firstCall == DELETE_FIRST) held else phone.server.holdNext(DELETE_FIRST)
        held.takeIf { it !== deletion }?.release?.complete(Unit)
        deletion.arrived.await()
        when (end) {
            End.DELETION_LOST -> phone.server.lostAnswers += DELETE_FIRST
            End.ANSWER_LOST -> phone.server.lostAnswers += CREATE
            End.ANSWERED -> Unit
        }
        deletion.release.complete(Unit)
        step.join()
        phone.restore(from = saved)
        phone.ready()
    }

    /** WIZ-06: the restored screen still has the first key, or the ID of the first purifier. */
    @Test
    fun aRegistrationThatWentOnInTheBackgroundLeavesOnePurifier() {
        for (firstCall in listOf(CREATE, DELETE_FIRST)) for (end in End.entries) for (model in listOf("B-2", "A-1")) runBlocking {
            afterLostAnswer(MapSettings()) { phone, purifiers ->
                // The deletion comes first once the repeated registration was answered.
                if (firstCall == DELETE_FIRST) assertEquals("p1", phone.save())
                endInTheBackground(phone, firstCall, end)
                // A registered purifier keeps its model.
                val last = phone.state.value.fixedModelCode ?: model
                phone.finish(last)
                val id = phone.save()
                assertEquals(listOf(id), purifiers.ids, "$firstCall $end $model")
                assertEquals(last, purifiers.single.modelCode, "$firstCall $end $model")
            }
        }
    }

    /** The screen works on during its exit animation, so the running request still ends there. */
    @Test
    fun aRequestThatEndsAfterTheWizardWasLeftIsNotKept() {
        for (call in listOf(CREATE, DELETE_FIRST)) runBlocking {
            val settings = MapSettings()
            afterLostAnswer(settings) { phone, purifiers ->
                phone.finish("B-2")
                val held = phone.server.holdNext(call)
                val step = launch { phone.save() }
                held.arrived.await()
                assertEquals(1, settings.size)
                phone.registrations!!.clear()
                held.release.complete(Unit)
                step.join()
                assertEquals(listOf("p2"), purifiers.ids)
                assertEquals(0, settings.size, call)
            }
        }
    }

    /** The restored wizard opens its run again, so what it does next is kept too. */
    @Test
    fun theProgressIsStillKeptAfterARestore() = listOf(true, false).forEach { appEnded ->
        runBlocking {
            afterLostAnswer(MapSettings()) { phone, purifiers ->
                phone.restore(appEnded)
                phone.ready()
                phone.finish("A-1")
                assertEquals("p1", phone.save())
                val store = phone.registrations!!
                assertEquals("p1", store.load(assertNotNull(store.openRun))?.createdId)
                assertEquals(listOf("p1"), purifiers.ids)
            }
        }
    }

    /** Also when the end of the first wizard was not noticed. */
    @Test
    fun aNewWizardDoesNotTakeOverTheKeyOfAnotherOne() = afterLostAnswer { phone, purifiers ->
        phone.openWizard()
        phone.ready()
        assertEquals(ROUTE, phone.target.context)
        phone.finish("A-1")
        assertEquals("p2", phone.save())
        assertEquals(listOf("p1", "p2"), purifiers.ids)
        assertEquals(2, purifiers.keys.distinct().size)
        assertFalse(phone.server.calls.any { it.startsWith("DELETE") })
    }
}

private const val CREATE = "POST /v1/purifiers"
private const val DELETE_FIRST = "DELETE /v1/purifiers/p1?if_no_sensor=true"

/** Runs the task that follows [delayNext] 50 ms late. */
private class LateDispatcher(private val scope: CoroutineScope) : CoroutineDispatcher() {
    private val main = scope.coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
    var delayNext = false

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        if (!delayNext) return main.dispatch(context, block)
        delayNext = false
        scope.launch {
            delay(50)
            block.run()
        }
    }
}

private val ROUTE = Route.DeviceSettings.consumer(NEW_PURIFIER_ID, "주방", "A-1")

private fun purifier(id: String) = """{"id":"$id","nickname":"주방","model_code":"A-1","catalog_model_id":"a",
 "filtration_type":"direct","management_type":"self","prv_pressure_ckgf_cm2":200,"household_size":null,"address":null,
 "installed_on":"2026-12-01","filters":[{"id":"f1","stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":6,
 "rated_capacity_ml":null,"baseline_ml":0,"installed_on":"2026-12-01"}],"devices":[],"created_at":1797300000}"""

private const val USAGE = """{"purifier_id":"p1","total_ml":0,"today_ml":0,"daily_avg_ml":0,"recent_daily":[],
 "last_seen_at":null,"filters":[]}"""

private const val CATALOG = """[
 {"id":"a","maker_group":"major","maker_name":"제조사","model_name":"정수기 A","model_code":"A-1","variant_codes":[],
  "filtration_type":"direct","presets":[
   {"management_type":"self","filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":6,"rated_capacity_ml":null}]},
   {"management_type":"visit_4m","filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":4,"rated_capacity_ml":null}]}]},
 {"id":"b","maker_group":"major","maker_name":"제조사","model_name":"정수기 B","model_code":"B-2","variant_codes":[],
  "filtration_type":"direct","presets":[
   {"management_type":"self","filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":6,"rated_capacity_ml":null}]}]}]"""
