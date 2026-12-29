package com.senplo.plocare.sensor

import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.network.NOW
import com.senplo.plocare.network.PloCareApi
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SensorCodeStoreTest {
    private val first = SensorLabel("SENPLO_00000A", "0000000a")
    private val second = SensorLabel("SENPLO_00000B", "0000000b")
    private val storage = FakeSecretStorage()
    private val codes = SensorCodeStore(storage)

    @Test
    fun aCodeServesOnlyItsSensorAtItsPurifier() = runTest {
        codes.save(first, "p1", listOf(first.name))
        // A new start of the app.
        val restarted = SensorCodeStore(storage)
        assertEquals(first, restarted.find("p1", listOf(first.name)))
        assertNull(restarted.find("p1", listOf(second.name)))
        assertNull(restarted.find("p1", emptyList()))
        // The same sensor at a purifier of another account.
        assertNull(restarted.find("p2", listOf(first.name)))
        assertFalse(restarted.hasCodeFor("p2"))
    }

    @Test
    fun aSensorThatMovedHasOneEntry() = runTest {
        codes.save(first, "p1", listOf(first.name))
        codes.save(first, "p2", emptyList())
        assertFalse(codes.hasCodeFor("p1"))
        assertEquals(first, codes.find("p2", listOf(first.name)))
    }

    @Test
    fun aSensorThatAnotherPhoneReplacedIsNotUsed() = runTest {
        codes.save(first, "p1", listOf(first.name))
        // The server keeps the replaced sensor on the list, and it comes first while it still has power.
        assertNull(codes.find("p1", listOf(second.name, first.name)))
        assertNull(codes.find("p1", listOf(first.name, second.name)))
    }

    @Test
    fun aReplacementInThisAppDeletesTheOldCode() = runTest {
        codes.save(first, "p1", listOf(first.name))
        codes.save(second, "p1", listOf(first.name), replaces = true)
        assertFalse("0000000a" in storage.value!!)
        assertEquals(second, codes.find("p1", listOf(second.name, first.name)))

        // The wizard still has the list from before the first replacement.
        val third = SensorLabel("SENPLO_00000C", "0000000c")
        codes.save(third, "p1", listOf(first.name), replaces = true)
        assertEquals(third, codes.find("p1", listOf(third.name, second.name, first.name)))
    }

    @Test
    fun onlyTheRefusedCodeIsDeleted() = runTest {
        codes.save(first, "p1", listOf(first.name))
        assertFalse(codes.deleteRefused(SensorLabel(first.name, "ffffffff")))
        assertEquals(first, codes.find("p1", listOf(first.name)))
        assertTrue(codes.deleteRefused(first))
        assertNull(storage.value)
    }

    @Test
    fun anUnreadableStoreCountsAsEmptyAndWorksAgain() = runTest {
        codes.save(first, "p1", listOf(first.name))
        storage.broken = true
        assertNull(codes.find("p1", listOf(first.name)))
        assertNull(storage.value)

        codes.save(first, "p1", listOf(first.name))
        assertEquals(first, codes.find("p1", listOf(first.name)))

        storage.refusesWrites = true
        codes.save(second, "p2", listOf(second.name))
        assertNull(storage.value)

        storage.value = "{"
        assertFalse(codes.hasCodeFor("p1"))
        assertNull(storage.value)
    }

    @Test
    fun aSaveThatWaitedForADeletionBringsNothingBack() = runTest {
        val slow = SensorCodeStore(storage, StandardTestDispatcher(testScheduler))
        for (deletion in listOf<suspend () -> Unit>({ slow.clear() }, { slow.deletePurifier("p1") })) {
            joinAll(
                launch(start = CoroutineStart.UNDISPATCHED) { deletion() },
                launch(start = CoroutineStart.UNDISPATCHED) { slow.save(first, "p1", listOf(first.name)) },
            )
            assertNull(storage.value)
        }
        slow.save(first, "p1", listOf(first.name))
        assertEquals(first, slow.find("p1", listOf(first.name)))

        // The save comes while the deletion runs.
        for (deletion in listOf<suspend () -> Unit>({ slow.clear() }, { slow.deletePurifier("p1") })) {
            slow.save(first, "p1", listOf(first.name))
            storage.onDelete = {
                storage.onDelete = {}
                launch(start = CoroutineStart.UNDISPATCHED) { slow.save(first, "p1", listOf(first.name)) }
            }
            deletion()
            testScheduler.advanceUntilIdle()
            assertNull(storage.value)
        }
    }

    /** Two purifiers with a stored code, and what is left of it after [action]. */
    private suspend fun leftAfter(server: FakeServer, action: suspend (PloCareApi) -> Unit): List<String> {
        codes.save(first, "p1", listOf(first.name))
        codes.save(second, "p2", listOf(second.name))
        action(server.api)
        return listOf("p1", "p2").filter { codes.hasCodeFor(it) }
    }

    @Test
    fun theUsersOwnSignOutAndDeletionsDeleteCodes() = runTest {
        val server = FakeServer(sensorCodes = codes)
        server.on("DELETE /v1/purifiers/p1", Answer(204), Answer(503), Answer(404))
        assertEquals(listOf("p2"), leftAfter(server) { it.deletePurifier("p1") })
        assertEquals(listOf("p1", "p2"), leftAfter(server) { assertFailsWith<ApiException> { it.deletePurifier("p1") } })
        // Already deleted, e.g. by a request whose answer was lost.
        assertEquals(listOf("p2"), leftAfter(server) { assertFailsWith<ApiException> { it.deletePurifier("p1") } })

        server.on("DELETE /v1/auth/account", Answer(503), Answer(204))
        assertEquals(listOf("p1", "p2"), leftAfter(server) { assertFailsWith<ApiException> { it.deleteAccount() } })
        assertEquals(emptyList(), leftAfter(server) { it.deleteAccount() })

        server.sessions.save(AppSession("session-2", NOW + 100))
        server.on("POST /v1/auth/logout", Answer(204))
        assertEquals(emptyList(), leftAfter(server) { it.signOut() })
        server.sessions.save(AppSession("session-3", NOW + 100))
        server.offline = true
        assertEquals(emptyList(), leftAfter(server) { it.signOut() })
        assertNull(storage.value)
    }

    @Test
    fun aSessionThatEndedByItselfKeepsTheCodes() = runTest {
        val refused = FakeServer(sensorCodes = codes)
        refused.on("GET /v1/purifiers", Answer(401))
        assertEquals(listOf("p1", "p2"), leftAfter(refused) { assertFailsWith<ApiException.Unauthorized> { it.purifiers() } })
        assertNull(refused.sessions.session.value)

        val expired = FakeServer(sensorCodes = codes)
        assertNotNull(expired.sessions.current())
        expired.now += 101
        assertEquals(listOf("p1", "p2"), leftAfter(expired) { assertNull(it.sessions.current()) })
    }
}
