package com.senplo.plocare.network

import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.ManagementType
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

private const val CREATE = "POST /v1/purifiers"
private const val DELETE_FIRST = "DELETE /v1/purifiers/p1?if_no_sensor=true"
private const val PLAIN_DELETE_FIRST = "DELETE /v1/purifiers/p1"

private const val CATALOG = """[
 {"id":"a","maker_group":"major","maker_name":"제조사","model_name":"정수기 A","model_code":"A-1","variant_codes":["A-1W"],
  "filtration_type":"direct","presets":[
   {"management_type":"self","filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":6,"rated_capacity_ml":1500001}]},
   {"management_type":"visit_4m","filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment","cycle_months":4,"rated_capacity_ml":null}]}]},
 {"id":"b","maker_group":"major","maker_name":"제조사","model_name":"정수기 B","model_code":"B-2","variant_codes":[],
  "filtration_type":"tank","presets":[
   {"management_type":"self","filters":[{"stage":1,"name":"복합","filter_type":"composite","cycle_months":8,"rated_capacity_ml":null}]}]}]"""

/** A registration whose answer was lost, repeated in the same wizard run (WIZ-04). */
class PurifierSetupLostAnswerTest {
    private val catalog = HttpClientFactory.createJson()
        .decodeFromString<List<CatalogModelResponse>>(CATALOG).map { it.toDomain() }
    private val server = FakeServer()
    private val purifiers = FakePurifiers(server, CATALOG)
    private var progress = RegistrationProgress()
    private val setup = PurifierSetup(server.api) { progress = it }

    private val fromCatalog = PurifierSetupInput("주방", "A-1", ManagementType.SELF, 2.0, filters = null, catalog = catalog[0])
    private val byHand = PurifierSetupInput(
        nickname = "주방",
        modelCode = "X-9",
        managementType = ManagementType.SELF,
        pressureKgf = null,
        filters = listOf(PurifierSetupFilter(1, "세디먼트", FilterType.SEDIMENT, 1_500.0), PurifierSetupFilter(2, "기타", FilterType.UNSPECIFIED)),
    )

    private fun deletions() = server.calls.filter { it.startsWith("DELETE") }

    private suspend fun loseAnswer(input: PurifierSetupInput, call: String = CREATE) {
        server.lostAnswers += call
        assertFailsWith<ApiException.Offline> { setup.save(null, input) }
    }

    /** The first purifier stays, and is changed only when [updates]. */
    private suspend fun keeps(first: PurifierSetupInput, second: PurifierSetupInput, updates: Boolean) {
        loseAnswer(first)
        assertEquals("p1", setup.save(null, second))
        assertEquals("p1", purifiers.single.id)
        assertEquals(1, purifiers.keys.distinct().size)
        assertEquals(emptyList(), deletions())
        assertEquals(updates, "PATCH /v1/purifiers/p1" in server.calls)
        assertEquals(RegistrationProgress(createdId = "p1"), progress)
    }

    /** The first purifier gives way to one with a new key. */
    private suspend fun replaces(first: PurifierSetupInput, second: PurifierSetupInput) {
        loseAnswer(first)
        assertEquals("p2", setup.save(null, second))
        assertEquals("p2", purifiers.single.id)
        assertEquals(3, purifiers.keys.size)
        assertEquals(purifiers.keys[0], purifiers.keys[1])
        assertNotEquals(purifiers.keys[1], purifiers.keys[2])
    }

    @Test
    fun aRepeatWithTheSameCatalogAnswersChangesNothing() = runTest { keeps(fromCatalog, fromCatalog, updates = false) }

    @Test
    fun aRepeatWithTheSameHandEnteredModelChangesNothing() = runTest { keeps(byHand, byHand, updates = false) }

    @Test
    fun anotherCodeOfTheSameModelIsNoDifference() = runTest {
        keeps(fromCatalog.copy(modelCode = "A-1W"), fromCatalog, updates = false)
    }

    @Test
    fun anotherPressureIsUpdated() = runTest {
        keeps(fromCatalog, fromCatalog.copy(pressureKgf = 3.0), updates = true)
        assertEquals(300, purifiers.single.prvPressureCkgfCm2)
    }

    @Test
    fun anotherManagementTypeOfAHandEnteredModelIsUpdated() = runTest {
        keeps(byHand, byHand.copy(managementType = ManagementType.VISIT_4M), updates = true)
        assertEquals(ApiManagementType.VISIT_4M, purifiers.single.managementType)
    }

    @Test
    fun anotherModelReplacesThePurifier() = runTest {
        replaces(fromCatalog, fromCatalog.copy(modelCode = "B-2", catalog = catalog[1]))
        assertEquals("B-2", purifiers.single.modelCode)
        assertEquals(8, purifiers.single.filters.single().cycleMonths)
    }

    @Test
    fun anotherManagementTypeOfACatalogModelReplacesThePurifier() = runTest {
        replaces(fromCatalog, fromCatalog.copy(managementType = ManagementType.VISIT_4M))
        assertEquals(4, purifiers.single.filters.single().cycleMonths)
    }

    @Test
    fun otherFiltersReplaceThePurifier() = runTest {
        replaces(byHand, byHand.copy(filters = byHand.filters!!.take(1)))
        assertEquals(1, purifiers.single.filters.size)
    }

    @Test
    fun handEnteredFiltersOfACatalogCodeAreReplacedByTheCatalogOnes() = runTest {
        replaces(byHand.copy(modelCode = "A-1", pressureKgf = 2.0), fromCatalog)
        assertEquals(1, purifiers.single.filters.size)
    }

    @Test
    fun anotherStartDayReplacesThePurifier() = runTest {
        replaces(fromCatalog, fromCatalog.copy(installedOn = LocalDate(2026, 10, 3)))
        assertEquals(LocalDate(2026, 10, 3), purifiers.single.installedOn)
    }

    @Test
    fun aStartDayTakenBackReplacesThePurifier() = runTest {
        replaces(fromCatalog.copy(installedOn = LocalDate(2026, 10, 3)), fromCatalog)
        assertNull(purifiers.single.installedOn)
    }

    @Test
    fun anEmptyPressureIsNoDifference() = runTest {
        keeps(fromCatalog, fromCatalog.copy(pressureKgf = null), updates = false)
        assertEquals(200, purifiers.single.prvPressureCkgfCm2)
    }

    /** Its deletion could not be undone. */
    @Test
    fun aPurifierWithASensorStaysAndTheOtherAnswersRegisterANewOne() = runTest {
        loseAnswer(fromCatalog)
        purifiers.addSensor("p1")
        assertEquals("p2", setup.save(null, fromCatalog.copy(modelCode = "B-2", catalog = catalog[1])))
        assertFalse(server.calls.any { it.startsWith("DELETE") || it.startsWith("PATCH") })
        assertEquals(listOf("p1", "p2"), purifiers.ids)
        assertEquals(3, purifiers.keys.size)
        assertEquals(purifiers.keys[0], purifiers.keys[1])
        assertNotEquals(purifiers.keys[1], purifiers.keys[2])
        assertEquals(RegistrationProgress(createdId = "p2"), progress)
    }

    /** The user goes back after the repeat found the purifier in use; an update in between does not forget that. */
    @Test
    fun aKeptPurifierWithASensorStaysWhenTheAnswersChangeLater() = runTest {
        loseAnswer(fromCatalog)
        purifiers.addSensor("p1")
        assertEquals("p1", setup.save(null, fromCatalog))
        assertEquals("p1", setup.save(null, fromCatalog.copy(pressureKgf = 3.0)))
        assertEquals("p2", setup.save(null, fromCatalog.copy(installedOn = LocalDate(2026, 10, 3))))
        assertFalse(server.calls.any { it.startsWith("DELETE") })
        assertEquals(listOf("p1", "p2"), purifiers.ids)
        assertNotEquals(purifiers.keys[1], purifiers.keys[2])

        // The run made the claim for p2 itself, so its own sensor does not keep it.
        setup.createClaim("p2")
        purifiers.addSensor("p2")
        assertEquals("p3", setup.save(null, fromCatalog.copy(modelCode = "B-2", catalog = catalog[1])))
        assertEquals(listOf("p1", "p3"), purifiers.ids)
    }

    @Test
    fun theKeyIsKnownBeforeTheRequestLeavesAndStaysUntilTheAnswer() = runTest {
        server.offline = true
        assertFailsWith<ApiException.Offline> { setup.save(null, fromCatalog) }
        val key = assertNotNull(progress.key)
        server.offline = false
        loseAnswer(fromCatalog)
        assertEquals("p1", setup.save(null, fromCatalog))
        assertEquals(listOf<String?>(key, key), purifiers.keys)
        assertFalse(key in progress.toString())
        assertFalse(key in RegistrationProgress(key = key).toString())
    }

    @Test
    fun aLostUpdateIsRepeated() = runTest {
        loseAnswer(fromCatalog)
        val changed = fromCatalog.copy(pressureKgf = 3.0)
        server.lostAnswers += "PATCH /v1/purifiers/p1"
        assertFailsWith<ApiException.Offline> { setup.save(null, changed) }
        assertEquals("p1", setup.save(null, changed.copy(pressureKgf = 2.5)))
        assertEquals("p1", purifiers.single.id)
        assertEquals(250, purifiers.single.prvPressureCkgfCm2)
    }

    /** Also when the user goes back to the first model, which the server no longer has. */
    @Test
    fun aLostDeletionDoesNotBlockTheWizard() = runTest {
        setup.save(null, fromCatalog)
        loseAnswer(fromCatalog.copy(modelCode = "B-2", catalog = catalog[1]), DELETE_FIRST)
        assertEquals(RegistrationProgress(obsoleteId = "p1"), progress)
        assertEquals("p2", setup.save(null, fromCatalog))
        assertEquals("p2", purifiers.single.id)
        assertEquals(2, purifiers.keys.distinct().size)
    }

    @Test
    fun aDeletionThatFailedIsRepeated() = runTest {
        setup.save(null, fromCatalog)
        server.on(DELETE_FIRST, Answer(503))
        val answer = server.handler!!
        server.handler = { call, body -> if (call == DELETE_FIRST) null else answer(call, body) }
        val other = fromCatalog.copy(modelCode = "B-2", catalog = catalog[1])
        assertFailsWith<ApiException.Status> { setup.save(null, other) }
        server.handler = answer
        assertEquals("p2", setup.save(null, other))
        assertEquals("p2", purifiers.single.id)
    }

    private val otherModel = fromCatalog.copy(modelCode = "B-2", catalog = catalog[1])

    /** Another phone connects a sensor after this run last saw the purifier. */
    @Test
    fun aSensorConnectedMeanwhileKeepsThePurifierAndItIsNotDeletedLater() = runTest {
        setup.save(null, fromCatalog)
        purifiers.addSensor("p1")
        // The new registration fails once after the refused deletion.
        server.lostAnswers += CREATE
        assertFailsWith<ApiException.Offline> { setup.save(null, otherModel) }
        assertNull(progress.obsoleteId)
        assertNotNull(progress.key)
        assertEquals("p2", setup.save(null, otherModel))
        assertEquals("p3", setup.save(null, fromCatalog))

        assertEquals(listOf("p1", "p3"), purifiers.ids)
        assertEquals(listOf(DELETE_FIRST, "DELETE /v1/purifiers/p2?if_no_sensor=true"), deletions())
        assertEquals(3, purifiers.keys.distinct().size)
        assertEquals(RegistrationProgress(createdId = "p3"), progress)
    }

    @Test
    fun aPurifierThatIsGoneDoesNotStopTheNewRegistration() = runTest {
        setup.save(null, fromCatalog)
        purifiers.remove("p1")
        assertEquals("p2", setup.save(null, otherModel))
        assertEquals(listOf(DELETE_FIRST), deletions())
        assertEquals("p2", purifiers.single.id)
    }

    /** The sensor can be the one that the user has just set up, so no duplicate is left. */
    @Test
    fun aPurifierWithAClaimOfThisRunIsDeletedWithItsSensor() = runTest {
        setup.save(null, fromCatalog)
        setup.createClaim("p1")
        purifiers.addSensor("p1")
        server.lostAnswers += PLAIN_DELETE_FIRST
        assertFailsWith<ApiException.Offline> { setup.save(null, otherModel) }
        assertEquals("p2", setup.save(null, otherModel))
        assertEquals(listOf(PLAIN_DELETE_FIRST, PLAIN_DELETE_FIRST), deletions())
        assertEquals("p2", purifiers.single.id)
    }

    /** The app does not know whose sensor it is, so it stays. */
    @Test
    fun aRestoredRunDeletesOnlyWithoutASensor() = runTest {
        for (sensor in listOf(false, true)) {
            val phone = FakeServer()
            val stored = FakePurifiers(phone, CATALOG)
            var saved = RegistrationProgress()
            val before = PurifierSetup(phone.api) { saved = it }
            before.save(null, fromCatalog)
            before.createClaim("p1")
            if (sensor) stored.addSensor("p1")
            // The app ends while the deletion runs; it did not reach the server.
            phone.offline = true
            assertFailsWith<ApiException.Offline> { before.save(null, otherModel) }
            phone.offline = false
            assertEquals(RegistrationProgress(obsoleteId = "p1"), saved)

            assertEquals("p2", PurifierSetup(phone.api, progress = saved) { saved = it }.save(null, otherModel))
            assertEquals(listOf(DELETE_FIRST), phone.calls.filter { it.startsWith("DELETE") })
            assertEquals(if (sensor) listOf("p1", "p2") else listOf("p2"), stored.ids)
            assertEquals(RegistrationProgress(createdId = "p2"), saved)
        }
    }

    /** A conflict of another kind is a failure, as before. */
    @Test
    fun anotherConflictStopsTheRegistration() = runTest {
        setup.save(null, fromCatalog)
        val answer = server.handler!!
        server.handler = { call, body ->
            if (call == DELETE_FIRST) Answer(409, """{"code":"something_else"}""") else answer(call, body)
        }
        assertFailsWith<ApiException.Status> { setup.save(null, otherModel) }
        assertEquals(RegistrationProgress(obsoleteId = "p1"), progress)
    }

    /** The live server ignores the key until the backend is deployed. */
    @Test
    fun aServerWithoutKeysWorksAsBefore() = runTest {
        val old = FakePurifiers(server, CATALOG, knowsKeys = false)
        loseAnswer(fromCatalog)
        assertEquals("p2", setup.save(null, fromCatalog.copy(installedOn = LocalDate(2026, 10, 3))))
        assertEquals(listOf("p1", "p2"), old.ids)
        assertFalse(server.calls.any { it.startsWith("DELETE") })
    }
}
