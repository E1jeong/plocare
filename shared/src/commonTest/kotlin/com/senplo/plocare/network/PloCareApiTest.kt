package com.senplo.plocare.network

import androidx.lifecycle.SavedStateHandle
import com.russhwolf.settings.MapSettings
import com.senplo.plocare.auth.GoogleUser
import com.senplo.plocare.auth.SessionStore
import com.senplo.plocare.domain.filter.FiltrationType
import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.ManagementType
import com.senplo.plocare.domain.filter.ReplacementSource
import com.senplo.plocare.domain.filter.buildWaterReportChart
import com.senplo.plocare.domain.filter.buildWaterReportHistory
import com.senplo.plocare.domain.filter.replacementDateRange
import com.senplo.plocare.sensor.SensorCalibration
import com.senplo.plocare.ui.consumer.AccountServer
import com.senplo.plocare.ui.consumer.ConsumerDeviceSession
import com.senplo.plocare.ui.consumer.DeviceLoadState
import com.senplo.plocare.ui.consumer.FILTERS_CHANGED_MESSAGE
import com.senplo.plocare.ui.consumer.UNDO_TOO_LATE_MESSAGE
import com.senplo.plocare.ui.consumer.filtercare.VisitPreference
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestDraft
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestResult
import com.senplo.plocare.ui.consumer.filtercare.VisitTimeWindow
import com.senplo.plocare.ui.settings.ModelCatalogStore
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate

private const val PURIFIER = """{"id":"p1","nickname":null,"model_code":"A-IN900","catalog_model_id":null,
 "filtration_type":null,"management_type":"visit_2m","prv_pressure_ckgf_cm2":250,"household_size":null,"address":null,
 "installed_on":"2026-12-01","filters":[{"id":"f1","stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":4,
 "rated_capacity_ml":1500000,"baseline_ml":2000,"installed_on":"2026-12-01"}],
 "devices":[{"id":"d1","mac":"A1B2C3E0EFF4"}],"created_at":1797300000}"""

private const val USAGE = """{"purifier_id":"p1","total_ml":12500,"today_ml":500,"daily_avg_ml":2500,
 "recent_daily":[{"date":"2026-12-17","vol_ml":2000},{"date":"2026-12-18","vol_ml":3000}],"last_seen_at":1797399000,"filters":[]}"""

private const val HISTORY = """[{"id":"r1","undo_until":1797486400,"replaced_on":"2026-12-10","source":"self","total_ml":9000,
 "filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment"},{"stage":2,"name":"프리카본","filter_type":"pre_carbon"}]}]"""

class PloCareApiTest {
    private val input = PurifierSetupInput(
        nickname = " 주방 ",
        modelCode = "A-IN900",
        managementType = ManagementType.VISIT_2M,
        pressureKgf = 2.0,
        filters = listOf(PurifierSetupFilter(1, "세디먼트", FilterType.SEDIMENT, 1_500.0), PurifierSetupFilter(2, "기타", FilterType.UNSPECIFIED, null)),
    )

    @Test
    fun signInKeepsTheSessionAcrossRestarts() = runTest {
        val settings = MapSettings()
        val server = FakeServer(settings, signedIn = false)
        server.on("POST /v1/auth/google", Answer(200, """{"session_token":"s-9","expires_at":${NOW + 10},"user_id":"u1"}"""))
        server.api.signIn(GoogleUser("google-token", "kim@x.kr", "김수정"))

        assertEquals("""{"id_token":"google-token"}""", server.bodies["POST /v1/auth/google"])
        assertNull(server.lastAuthorization)
        val restored = assertNotNull(SessionStore(settings) { NOW }.current())
        assertEquals("s-9", restored.token)
        assertEquals("김수정", restored.displayName)
        assertTrue("s-9" !in restored.toString())
        assertNull(SessionStore(settings) { NOW + 10 }.current())
    }

    @Test
    fun refusedGoogleTokenAndServerFailuresAreTold() = runTest {
        val server = FakeServer(signedIn = false)
        server.on("POST /v1/auth/google", Answer(401), Answer(503))
        assertFailsWith<ApiException.Unauthorized> { server.api.signIn(GoogleUser("x")) }
        assertEquals(503, assertFailsWith<ApiException.Status> { server.api.signIn(GoogleUser("x")) }.code)
        server.offline = true
        assertFailsWith<ApiException.Offline> { server.api.signIn(GoogleUser("x")) }
        assertNull(server.sessions.current())
    }

    @Test
    fun revokedSessionSignsOut() = runTest {
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(401))
        assertFailsWith<ApiException.Unauthorized> { server.api.purifiers() }
        assertEquals("Bearer session-1", server.lastAuthorization)
        assertNull(server.sessions.session.value)
    }

    @Test
    fun signOutWorksWithoutAConnection() = runTest {
        val server = FakeServer()
        server.offline = true
        server.api.signOut()
        assertNull(server.sessions.session.value)
    }

    @Test
    fun serverPurifierBecomesTheDomainModel() = runTest {
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(200, "[$PURIFIER]"))
        server.on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
        server.on("GET /v1/purifiers/p1/replacements", Answer(200, HISTORY))
        val device = PurifierServer(server.api).load().single()

        assertEquals(DEFAULT_PURIFIER_NAME, device.nickname)
        assertEquals(LocalDate(2026, 12, 1), device.installedOn)
        assertEquals(12.5, device.totalCumulativeL)
        assertEquals(ManagementType.VISIT_2M, device.managementType)
        assertEquals(2.5, device.prvPressureKgf)
        assertEquals(Instant.fromEpochSeconds(1_797_399_000), device.lastTelemetryAt)
        assertTrue(device.hasRegisteredSensor)
        val filter = device.filters.single()
        assertEquals(1_500.0, filter.ratedCapacityL)
        assertEquals(2.0, filter.baselineL)
        assertEquals(LocalDate(2027, 4, 1), filter.effectiveCycleExpiryDate(device.installedOn))

        // Today is not the last complete day, and the average leaves it out.
        val chart = buildWaterReportChart(device)
        assertEquals(listOf(2.0, 3.0, 0.5), chart.dailyUsageL)
        assertEquals(0.5, chart.todayL)
        assertEquals(2.5, chart.averageL)
        // Old filter IDs are gone, so the history carries its own filters.
        val history = buildWaterReportHistory(device).single()
        assertEquals("1•2단 묶음 교체", history.title)
        assertEquals(FilterType.SEDIMENT, history.filterType)
        assertEquals(ReplacementSource.SELF, device.replacementHistory.single().source)
    }

    @Test
    fun daysWithoutADrawComeOnlyFromTheServer() = runTest {
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(200, "[$PURIFIER]"))
        server.on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"))
        fun usage(noDrawDays: String) = Answer(200, USAGE.replace("\"filters\":[]", "\"filters\":[],\"no_draw_days\":$noDrawDays"))
        // The last answer is from a server without the field.
        server.on("GET /v1/purifiers/p1/usage", usage("5"), usage("null"), Answer(200, USAGE))
        val purifiers = PurifierServer(server.api)

        assertEquals(5, purifiers.load().single().noDrawDays)
        assertNull(purifiers.load().single().noDrawDays)
        assertNull(purifiers.load().single().noDrawDays)
    }

    /** WIZ-05: an automatic and a manual retry overlap, and the one that fails ends last. */
    @Test
    fun lateFailedReadKeepsTheResultOfASuccessfulOne() = runTest {
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(200, "[]"), Answer(500))
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        val firstArrived = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        server.beforeAnswer = {
            server.beforeAnswer = null
            firstArrived.complete(Unit)
            release.await()
        }
        val late = launch { session.refresh() }
        firstArrived.await()
        session.refresh()
        assertEquals(DeviceLoadState.Ready, session.loadState.value)

        release.complete(Unit)
        late.join()
        assertEquals(DeviceLoadState.Ready, session.loadState.value)

        // A failure of a read that started after the success still counts.
        session.refresh()
        assertIs<DeviceLoadState.Failed>(session.loadState.value)
    }

    private fun namedPurifiers(vararg names: String) = FakeServer().apply {
        on("GET /v1/purifiers", *names.map { Answer(200, "[${PURIFIER.replace("\"nickname\":null", "\"nickname\":\"$it\"")}]") }.toTypedArray())
        on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
        on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"))
    }

    @Test
    fun overlappingReadsKeepTheResultOfTheOneThatStartedLast() = runTest {
        // The held request takes its answer last, so the second name is the older read's.
        val server = namedPurifiers("새 이름", "옛 이름", "더 새 이름")
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        val held = server.holdNext("GET /v1/purifiers")
        val late = launch { session.refresh() }
        held.arrived.await()
        session.refresh()
        assertEquals("새 이름", session.selectedDevice().nickname)
        held.release.complete(Unit)
        late.join()
        assertEquals("새 이름", session.selectedDevice().nickname)
        assertEquals(DeviceLoadState.Ready, session.loadState.value)
        session.refresh()
        assertEquals("더 새 이름", session.selectedDevice().nickname)
    }

    @Test
    fun overlappingReadsThatEndInTheirOrderBothCount() = runTest {
        val server = namedPurifiers("먼저", "나중")
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        val first = server.holdNext("GET /v1/purifiers")
        val older = launch { session.refresh() }
        first.arrived.await()
        val second = server.holdNext("GET /v1/purifiers")
        val newer = launch { session.refresh() }
        second.arrived.await()
        first.release.complete(Unit)
        older.join()
        assertEquals("먼저", session.selectedDevice().nickname)
        second.release.complete(Unit)
        newer.join()
        assertEquals("나중", session.selectedDevice().nickname)
    }

    /** The user acts while the read of a return to the app still runs. */
    @Test
    fun aReadFromBeforeAChangeDoesNotTakeItBack() = runTest {
        val server = namedPurifiers("주방", "주방", "거실")
        server.on("PATCH /v1/purifiers/p1", Answer(200, PURIFIER))
        server.on("DELETE /v1/purifiers/p1", Answer(204))
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        session.refresh()
        val rename = server.holdNext("GET /v1/purifiers")
        val read = launch { session.refreshOnReturn() }
        rename.arrived.await()
        assertNull(session.renameDevice("p1", "거실"))
        rename.release.complete(Unit)
        read.join()
        assertEquals("거실", session.selectedDevice().nickname)
        // It asks again, so the usage is still a new one.
        assertEquals(3, server.calls.count { it == "GET /v1/purifiers" })

        // The read brings the list without the purifier before the answer to the removal arrives.
        val removal = server.holdNext("DELETE /v1/purifiers/p1")
        val remove = launch { assertNull(session.removeDevice("p1")) }
        removal.arrived.await()
        server.on("GET /v1/purifiers", Answer(200, "[]"))
        session.refreshOnReturn()
        removal.release.complete(Unit)
        remove.join()
        assertEquals(emptyList(), session.devices.value)
    }

    @Test
    fun onlyAFailedReturnKeepsTheScreenOfAnEmptyList() = runTest {
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(500), Answer(200, "[]"), Answer(500))
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        fun keeps() = assertIs<DeviceLoadState.Failed>(session.loadState.value).keepsEmptyList
        session.refreshOnReturn()
        assertFalse(keeps())
        session.refreshOnReturn()
        assertEquals(DeviceLoadState.Ready, session.loadState.value)
        repeat(2) {
            session.refreshOnReturn()
            assertTrue(keeps())
        }
        // For example after the wizard registered the first purifier.
        session.refresh()
        assertFalse(keeps())
    }

    private fun purifiers(vararg ids: String) = Answer(200, ids.joinToString(",", "[", "]") { PURIFIER.replace("\"p1\"", "\"$it\"") })

    /** A session that has read the purifiers [ids]. */
    private suspend fun loadedSession(server: FakeServer, vararg ids: String): ConsumerDeviceSession {
        server.on("GET /v1/purifiers", purifiers(*ids))
        for (id in arrayOf("p1", "p2", "p3")) {
            server.on("GET /v1/purifiers/$id/usage", Answer(200, USAGE))
            server.on("GET /v1/purifiers/$id/replacements", Answer(200, "[]"))
        }
        return ConsumerDeviceSession(
            SavedStateHandle(),
            server = PurifierServer(server.api),
            accountServer = AccountServer(server.api),
        ).also { it.refresh() }
    }

    /** [change] runs while a read waits; the read then gets the first of [answers] to the list, its repetition the next. */
    private suspend fun TestScope.changeDuringRead(
        server: FakeServer,
        session: ConsumerDeviceSession,
        vararg answers: Answer,
        read: suspend () -> Unit = { session.refreshOnReturn() },
        change: suspend () -> Unit,
    ) {
        val held = server.holdNext("GET /v1/purifiers")
        val running = launch { read() }
        held.arrived.await()
        change()
        server.on("GET /v1/purifiers", *answers)
        held.release.complete(Unit)
        running.join()
    }

    @Test
    fun aRemovedPurifierDoesNotComeBackWithAnOlderRead() = runTest {
        val server = FakeServer()
        val session = loadedSession(server, "p1", "p2")
        server.on("DELETE /v1/purifiers/p1", Answer(204))
        changeDuringRead(server, session, purifiers("p1", "p2"), purifiers("p2")) { assertNull(session.removeDevice("p1")) }
        assertEquals("p2", session.devices.value.single().id)
    }

    @Test
    fun aReplacedFilterDoesNotComeBackWithAnOlderRead() = runTest {
        val server = FakeServer()
        val session = loadedSession(server, "p1")
        val replaced = Answer(200, "[${PURIFIER.replace("\"f1\"", "\"f2\"")}]")
        server.on("POST /v1/purifiers/p1/replacements", Answer(201, PURIFIER))
        changeDuringRead(server, session, purifiers("p1"), replaced) {
            server.on("GET /v1/purifiers", Answer(500))
            assertNull(session.replaceFilters(listOf("f1")))
        }
        assertEquals("f2", session.selectedDevice().filters.single().id)
        assertEquals(DeviceLoadState.Ready, session.loadState.value)
    }

    /** The read after the undo fails, so only the older one brings a list. */
    @Test
    fun anUndoneReplacementDoesNotComeBackWithAnOlderRead() = runTest {
        for (status in intArrayOf(200, 404)) {
            val server = FakeServer()
            val session = loadedSession(server, "p1")
            server.on("GET /v1/purifiers/p1/replacements", Answer(200, HISTORY))
            session.refresh()
            server.on("DELETE /v1/purifiers/p1/replacements/r1", Answer(status, PURIFIER))
            server.on("GET /v1/purifiers/p1/replacements", Answer(200, HISTORY), Answer(200, "[]"))
            changeDuringRead(server, session, purifiers("p1")) {
                server.on("GET /v1/purifiers", Answer(500))
                assertNull(session.undoReplacement("p1", "r1"))
                assertIs<DeviceLoadState.Failed>(session.loadState.value)
            }
            assertEquals(emptyList(), session.selectedDevice().replacementHistory)
            assertEquals(DeviceLoadState.Ready, session.loadState.value)
        }
    }

    /** Another phone replaced the filter. The read after the refused [request] fails, so only the older one, repeated, can bring a list. */
    private suspend fun TestScope.refusedDuringRead(request: suspend (FakeServer, ConsumerDeviceSession) -> Unit) {
        val replaced = Answer(200, "[${PURIFIER.replace("\"f1\"", "\"f2\"")}]")
        for (repeated in listOf(replaced, Answer(500))) {
            val server = FakeServer()
            val session = loadedSession(server, "p1")
            changeDuringRead(server, session, purifiers("p1"), repeated) {
                server.on("GET /v1/purifiers", Answer(500))
                request(server, session)
                assertIs<DeviceLoadState.Failed>(session.loadState.value)
            }
            if (repeated == replaced) {
                assertEquals("f2", session.selectedDevice().filters.single().id)
                assertEquals(DeviceLoadState.Ready, session.loadState.value)
            } else {
                // The old filters are still shown, so the failure must be too.
                assertEquals("f1", session.selectedDevice().filters.single().id)
                assertIs<DeviceLoadState.Failed>(session.loadState.value)
            }
        }
    }

    @Test
    fun aRefusedReplacementRepeatsAnOlderRead() = runTest {
        refusedDuringRead { server, session ->
            server.on("POST /v1/purifiers/p1/replacements", Answer(409))
            assertNotNull(session.replaceFilters(listOf("f1")))
        }
    }

    @Test
    fun aRefusedVisitRequestRepeatsAnOlderRead() = runTest {
        refusedDuringRead { server, session ->
            server.on("POST /v1/visit-requests", Answer(409, """{"code":"filter_not_current"}"""))
            val draft = VisitRequestDraft(
                contact = "010-****-5678",
                address = "서울",
                preferences = listOf(VisitPreference(LocalDate(2026, 12, 30), VisitTimeWindow.MORNING)),
                selectedFilterIds = setOf("f1"),
            )
            assertEquals(VisitRequestResult.FiltersChanged, session.requestVisit(draft))
        }
    }

    @Test
    fun theFailureOfANewerReadIsToldWhenOnlyAnOlderOneSucceeded() = runTest {
        val server = FakeServer()
        val session = loadedSession(server, "p1")
        server.on("GET /v1/purifiers", purifiers("p1"), Answer(500))
        val first = server.holdNext("GET /v1/purifiers")
        val older = launch { session.refresh() }
        first.arrived.await()
        val second = server.holdNext("GET /v1/purifiers")
        val newer = launch { session.refresh() }
        second.arrived.await()
        first.release.complete(Unit)
        older.join()
        second.release.complete(Unit)
        newer.join()
        assertIs<DeviceLoadState.Failed>(session.loadState.value)
        assertEquals(1, session.devices.value.size)
    }

    @Test
    fun removingTheLastPurifierDuringAFailedReadKeepsTheEmptyScreen() = runTest {
        val server = FakeServer()
        val session = loadedSession(server, "p1")
        val reads = listOf<suspend () -> Unit>({ session.refreshOnReturn() }, { session.refresh() })
        for (read in reads) {
            server.on("GET /v1/purifiers", purifiers("p1"))
            session.refresh()
            server.on("DELETE /v1/purifiers/p1", Answer(204))
            changeDuringRead(server, session, purifiers("p1"), Answer(500), read = read) { assertNull(session.removeDevice("p1")) }
            assertEquals(emptyList(), session.devices.value)
            assertTrue(assertIs<DeviceLoadState.Failed>(session.loadState.value).keepsEmptyList)
        }
    }

    /** The failure was about the list with the purifier. */
    @Test
    fun removingTheLastPurifierAfterAFailedReadShowsTheEmptyScreen() = runTest {
        val server = FakeServer()
        val session = loadedSession(server, "p1")
        server.on("GET /v1/purifiers", Answer(500))
        session.refreshOnReturn()
        assertIs<DeviceLoadState.Failed>(session.loadState.value)
        server.on("DELETE /v1/purifiers/p1", Answer(204))
        assertNull(session.removeDevice("p1"))
        assertEquals(DeviceLoadState.Ready, session.loadState.value)
    }

    @Test
    fun aReturnKeepsThePurifierThatStandsInForARemovedOne() = runTest {
        val server = FakeServer()
        val session = loadedSession(server, "p1", "p2")
        session.select("p1")
        server.on("GET /v1/purifiers", purifiers("p2"))
        session.refresh()
        assertEquals("p2", session.selectedDevice().id)
        server.on("GET /v1/purifiers", purifiers("p3", "p2"))
        session.refreshOnReturn()
        assertEquals("p2", session.selectedDevice().id)
    }

    /** The wizard finished, but the list with its purifier has not arrived yet. */
    @Test
    fun aReturnStillWaitsForThePurifierOfTheWizard() = runTest {
        val server = FakeServer()
        val session = loadedSession(server, "p1")
        session.selectAfterRefresh("p2")
        server.on("GET /v1/purifiers", Answer(500), purifiers("p2", "p1"))
        session.refreshOnReturn()
        assertEquals("p1", session.selectedDevice().id)
        session.refreshOnReturn()
        assertEquals("p2", session.selectedDevice().id)
    }

    @Test
    fun sessionShowsServerPurifiersAndKeepsThemWhenARefreshFails() = runTest {
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(200, "[$PURIFIER]"), Answer(500))
        server.on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
        server.on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"))
        server.on("DELETE /v1/purifiers/p1", Answer(500), Answer(204))
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        assertEquals(emptyList(), session.devices.value)
        assertEquals(DeviceLoadState.Loading, session.loadState.value)

        session.refresh()
        assertEquals(DeviceLoadState.Ready, session.loadState.value)
        assertEquals("p1", session.selectedDevice().id)

        session.refresh()
        assertIs<DeviceLoadState.Failed>(session.loadState.value)
        assertEquals(1, session.devices.value.size)

        // A purifier stays until the server deleted it.
        assertNotNull(session.removeDevice("p1"))
        assertEquals(1, session.devices.value.size)
        assertNull(session.removeDevice("p1"))
        assertEquals(emptyList(), session.devices.value)
    }

    @Test
    fun replacementIsRecordedOnceAndAConflictReadsThePurifierAgain() = runTest {
        val replaced = PURIFIER.replace("\"f1\"", "\"f2\"").replace("\"baseline_ml\":2000", "\"baseline_ml\":12500")
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(200, "[$PURIFIER]"), Answer(200, "[$replaced]"))
        server.on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
        server.on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"), Answer(200, HISTORY))
        server.on("POST /v1/purifiers/p1/replacements", Answer(500), Answer(201, replaced), Answer(409))
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        session.refresh()

        // A failure records nothing.
        assertNotNull(session.replaceFilters(listOf("f1")))
        assertEquals("f1", session.selectedDevice().filters.single().id)
        assertEquals(1, server.calls.count { it == "GET /v1/purifiers" })

        assertNull(session.replaceFilters(listOf("f1")))
        assertEquals("""{"filter_ids":["f1"]}""", server.bodies["POST /v1/purifiers/p1/replacements"])
        assertEquals("f2", session.selectedDevice().filters.single().id)
        assertEquals(12.5, session.selectedDevice().filters.single().baselineL)
        assertEquals(1, session.selectedDevice().replacementHistory.size)

        assertEquals(FILTERS_CHANGED_MESSAGE, session.replaceFilters(listOf("f1")))
        assertEquals(3, server.calls.count { it == "GET /v1/purifiers" })
        assertEquals(1, session.selectedDevice().replacementHistory.size)
    }

    @Test
    fun calibrationSendsTheSensorMeasurement() = runTest {
        val server = FakeServer()
        server.on("POST /v1/devices/d1/calibrations", Answer(201, """{"calibration_id":"c1","kv_ml_min":1500,"config_rev":2}"""))
        val response = server.api.calibrate("d1", SensorCalibration(events = 1, onMillis = 40_000, volumeMl = 1_000).toRequest())
        assertEquals(1_500, response.kvMlMin)
        assertEquals("""{"ref_ml":1000,"on_ms":40000,"events":1}""", server.bodies["POST /v1/devices/d1/calibrations"])
    }

    @Test
    fun replacementTakesAnEarlierDayAndCanBeUndone() = runTest {
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(200, "[$PURIFIER]"))
        server.on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
        server.on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"), Answer(200, HISTORY), Answer(200, HISTORY), Answer(200, "[]"))
        server.on("POST /v1/purifiers/p1/replacements", Answer(201, PURIFIER))
        server.on(
            "DELETE /v1/purifiers/p1/replacements/r1",
            Answer(500), Answer(409, """{"code":"undo_not_possible"}"""), Answer(200, PURIFIER), Answer(404),
        )
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        session.refresh()
        assertNull(session.replaceFilters(listOf("f1"), LocalDate(2026, 12, 10)))
        assertEquals("""{"filter_ids":["f1"],"replaced_on":"2026-12-10"}""", server.bodies["POST /v1/purifiers/p1/replacements"])
        val record = session.selectedDevice().replacementHistory.single()
        assertTrue(record.canUndo(Instant.fromEpochSeconds(1_797_486_399)))
        assertFalse(record.canUndo(Instant.fromEpochSeconds(1_797_486_400)))

        // The server fails once, so the record stays.
        assertNotNull(assertNotNull(session.undoLastReplacement())())
        assertEquals(UNDO_TOO_LATE_MESSAGE, session.undoReplacement("p1", "r1"))
        assertNull(session.undoReplacement("p1", "r1"))
        assertEquals(emptyList(), session.selectedDevice().replacementHistory)
        // An undone record counts as undone.
        assertNull(session.undoReplacement("p1", "r1"))

        // The day can be no earlier than the latest install day of the chosen filters.
        val device = session.selectedDevice()
        assertEquals(LocalDate(2026, 12, 1)..LocalDate(2026, 12, 19), device.replacementDateRange(listOf("f1"), LocalDate(2026, 12, 19)))
        assertEquals(LocalDate(2026, 11, 1)..LocalDate(2026, 11, 1), device.replacementDateRange(listOf("f1"), LocalDate(2026, 11, 1)))
    }

    @Test
    fun recordedReplacementShowsEvenWhenTheRefreshFails() = runTest {
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(200, "[$PURIFIER]"), Answer(500))
        server.on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
        server.on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"))
        server.on("POST /v1/purifiers/p1/replacements", Answer(201, PURIFIER))
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        session.refresh()

        assertNull(session.replaceFilters(listOf("f1")))
        assertEquals(12.5, session.selectedDevice().filters.single().baselineL)
        assertEquals("1단 세디먼트", buildWaterReportHistory(session.selectedDevice()).single().title)
    }

    @Test
    fun renameSendsOnlyTheNameAndAFailureKeepsTheOldOne() = runTest {
        val server = FakeServer()
        server.on("GET /v1/purifiers", Answer(200, "[$PURIFIER]"))
        server.on("GET /v1/purifiers/p1/usage", Answer(200, USAGE))
        server.on("GET /v1/purifiers/p1/replacements", Answer(200, "[]"))
        server.on("PATCH /v1/purifiers/p1", Answer(500), Answer(200, PURIFIER))
        val session = ConsumerDeviceSession(SavedStateHandle(), server = PurifierServer(server.api))
        session.refresh()

        assertNotNull(session.renameDevice("p1", "거실"))
        assertEquals(DEFAULT_PURIFIER_NAME, session.selectedDevice().nickname)
        assertNull(session.renameDevice("p1", " 거실 "))
        assertEquals("""{"nickname":"거실"}""", server.bodies["PATCH /v1/purifiers/p1"])
        assertEquals("거실", session.selectedDevice().nickname)
    }

    @Test
    fun setupRegistersOnceAndReplacesOnlyItsOwnPurifierForAnotherModel() = runTest {
        val server = FakeServer()
        server.on("POST /v1/purifiers", Answer(201, PURIFIER), Answer(201, PURIFIER.replace("\"p1\"", "\"p2\"")))
        server.on("PATCH /v1/purifiers/p1", Answer(200, PURIFIER))
        server.on("DELETE /v1/purifiers/p1?if_no_sensor=true", Answer(204))
        val setup = PurifierSetup(server.api)

        assertEquals("p1", setup.save(null, input))
        assertEquals(
            """{"management_type":"visit_2m","nickname":"주방","model_code":"A-IN900","prv_pressure_ckgf_cm2":200,""" +
                """"filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","rated_capacity_ml":1500000},""" +
                """{"stage":2,"name":"기타","filter_type":"unspecified"}]}""",
            server.bodies.getValue("POST /v1/purifiers").replace(Regex(""","registration_key":"[0-9a-f-]{36}""""), ""),
        )
        // A retry registers nothing new.
        assertEquals("p1", setup.save(null, input))
        assertEquals(listOf("POST /v1/purifiers"), server.calls)
        assertEquals("p1", setup.save(null, input.copy(pressureKgf = 3.0)))
        assertEquals("""{"management_type":"visit_2m","prv_pressure_ckgf_cm2":300}""", server.bodies["PATCH /v1/purifiers/p1"])

        assertEquals("p2", setup.save(null, input.copy(modelCode = "B-200")))
        assertEquals(1, server.calls.count { it == "DELETE /v1/purifiers/p1?if_no_sensor=true" })

        // The server picks the filters of a catalog model only when it registers the purifier.
        server.on("POST /v1/purifiers", Answer(201, PURIFIER))
        val catalogSetup = PurifierSetup(server.api)
        catalogSetup.save(null, input.copy(filters = null))
        assertTrue("filters" !in server.bodies.getValue("POST /v1/purifiers"))
        catalogSetup.save(null, input.copy(filters = null, managementType = ManagementType.SELF))
        assertEquals(2, server.calls.count { it == "DELETE /v1/purifiers/p1?if_no_sensor=true" })
        // It sets the start day of the filters only then, too.
        catalogSetup.save(null, input.copy(filters = null, managementType = ManagementType.SELF, installedOn = LocalDate(2026, 10, 3)))
        assertEquals(3, server.calls.count { it == "DELETE /v1/purifiers/p1?if_no_sensor=true" })
        assertTrue("\"installed_on\":\"2026-10-03\"" in server.bodies.getValue("POST /v1/purifiers"))
        PurifierSetup(server.api).save("p1", input.copy(newCycles = mapOf("f1" to 6, "f2" to null)))
        assertEquals(
            """{"management_type":"visit_2m","prv_pressure_ckgf_cm2":200,""" +
                """"filters":[{"id":"f1","cycle_months":6},{"id":"f2","cycle_months":null}]}""",
            server.bodies["PATCH /v1/purifiers/p1"],
        )

        // An existing purifier is only updated.
        assertEquals("p1", PurifierSetup(server.api).save("p1", input.copy(modelCode = "B-200")))
        assertEquals("PATCH /v1/purifiers/p1", server.calls.last())
    }

    @Test
    fun catalogIsReadOnceAndCanBeRetried() = runTest {
        val server = FakeServer()
        val model = """[{"id":"m1","maker_group":"major","maker_name":"코웨이","model_name":"아이콘","model_code":"CP-7220N",
            "variant_codes":["CHP-7220N"],"filtration_type":"tank","presets":[{"management_type":null,"filters":[
            {"stage":1,"name":"나노트랩","filter_type":"membrane","cycle_months":null,"rated_capacity_ml":null}]}]}]"""
        server.on("GET /v1/catalog/models", Answer(503), Answer(200, model))
        val catalog = ModelCatalogStore(PurifierServer(server.api)::catalog)
        catalog.load()
        assertIs<ModelCatalogStore.State.Failed>(catalog.state.value)
        catalog.load()
        catalog.load()
        assertEquals(2, server.calls.size)
        val entry = assertIs<ModelCatalogStore.State.Ready>(catalog.state.value).models.single()
        assertEquals(listOf("CHP-7220N"), entry.variantCodes)
        assertEquals(FiltrationType.TANK, entry.filtrationType)
        assertEquals(emptyList(), entry.managementTypes)
        assertNull(entry.filtersFor(ManagementType.SELF).single().cycleMonths)
    }

    @Test
    fun registrationWaitsForTheServerToSeeTheSensor() = runTest {
        val server = FakeServer()
        server.on("POST /v1/devices/claims", Answer(201, """{"claim_id":"c1","claim_token":"secret-token","expires_at":1}"""))
        val pending = Answer(200, """{"claim_id":"c1","status":"pending","device_id":null,"mac":null,"expires_at":1}""")
        val registered = Answer(200, """{"claim_id":"c1","status":"registered","device_id":"d1","mac":"A1","expires_at":1}""")
        val expired = Answer(200, """{"claim_id":"c1","status":"expired","device_id":null,"mac":null,"expires_at":1}""")
        val setup = PurifierSetup(server.api, registrationTimeout = 300.milliseconds, pollInterval = 1.milliseconds)

        val claim = setup.createClaim("p1")
        assertEquals("""{"purifier_id":"p1"}""", server.bodies["POST /v1/devices/claims"])
        assertTrue("secret-token" !in claim.toString())

        server.on("GET /v1/devices/claims/c1", pending, pending, registered)
        setup.awaitRegistration(claim.claimId)
        assertEquals(3, server.calls.count { it == "GET /v1/devices/claims/c1" })

        server.on("GET /v1/devices/claims/c1", expired)
        assertFailsWith<SensorRegistrationException> { setup.awaitRegistration(claim.claimId) }
        server.on("GET /v1/devices/claims/c1", pending)
        assertFailsWith<SensorRegistrationException> { setup.awaitRegistration(claim.claimId) }
    }

    @Test
    fun deletedAccountSignsOutButAFailedDeletionDoesNot() = runTest {
        val server = FakeServer()
        server.on("DELETE /v1/auth/account", Answer(500), Answer(204))
        assertFailsWith<ApiException> { server.api.deleteAccount() }
        assertNotNull(server.sessions.session.value)
        server.api.deleteAccount()
        assertNull(server.sessions.session.value)
    }

    @Test
    fun renamedProfileIsKeptAcrossRestarts() {
        val settings = MapSettings()
        FakeServer(settings).sessions.rename("새 이름")
        val restored = SessionStore(settings) { NOW }.current()
        assertEquals("새 이름", restored?.displayName)
        assertEquals("session-1", restored?.token)
    }
}
