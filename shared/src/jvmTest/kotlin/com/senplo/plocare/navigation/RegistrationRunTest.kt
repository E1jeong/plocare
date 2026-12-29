package com.senplo.plocare.navigation

import androidx.compose.ui.test.ExperimentalTestApi
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.network.RegistrationProgress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** WIZ-06: the stored progress of a registration lives as long as its wizard is open. */
@OptIn(ExperimentalTestApi::class)
class RegistrationRunTest {
    private val progress = RegistrationProgress(key = "key-1")
    private val wizard = Route.DeviceSettings.consumer(NEW_PURIFIER_ID, "주방", "A-1")

    private fun withWizard(block: RestoredApp.() -> Unit) = withApp { app ->
        app.launch(consumerServer("p1").api)
        app.openFromLogin(Route.ConsumerMain, wizard)
        runOnIdle { app.registrations.save(app.run, progress) }
        app.block()
    }

    private val RestoredApp.run get() = assertNotNull(registrations.openRun)

    private fun RestoredApp.keptFor(run: String) = registrations.load(run)

    /**
     * The restored wizard reads its purifier, which is gone, while [leave] starts the exit animation. The answer comes
     * before the animation ends.
     */
    private fun leaveDuringTheRead(leave: RestoredApp.(FakeServer) -> Unit) = withApp { app ->
        app.launch(consumerServer("p1").api)
        app.openFromLogin(Route.ConsumerMain, wizard)
        runOnIdle { app.registrations.save(app.run, RegistrationProgress(createdId = "gone")) }
        // An empty list needs no further request, which would fail without a session.
        val server = consumerServer()
        val held = server.holdNext("GET /v1/purifiers")
        app.restore(server.api)
        waitUntil { held.arrived.isCompleted }
        assertEquals(1, app.stored.size)

        mainClock.autoAdvance = false
        runOnUiThread { app.leave(server) }
        repeat(3) { mainClock.advanceTimeByFrame() }
        assertEquals(0, app.stored.size)
        held.release.complete(Unit)
        // The answers come from another thread; the animation stands still meanwhile.
        repeat(8) {
            Thread.sleep(25)
            mainClock.advanceTimeByFrame()
            assertEquals(0, app.stored.size)
        }
        mainClock.autoAdvance = true
        app.pass()
        assertEquals(0, app.stored.size)
    }

    @Test
    fun aReadThatEndsDuringTheExitAnimationIsNotKept() = leaveDuringTheRead { nav.popBackStack() }

    @Test
    fun aReadThatEndsAfterTheSessionIsNotKept() = leaveDuringTheRead { it.sessions.clear() }

    @Test
    fun itStaysBelowTheFlowTestAndAfterARestore() = withWizard {
        val run = run
        open(Route.FlowTest("USER", "none", "주방"))
        pass()
        assertEquals(progress, keptFor(run))
        restore(consumerServer("p1").api)
        pass(6_000)
        assertTrue(isAt<Route.FlowTest>())
        assertEquals(progress, keptFor(run))
        back()
        assertTrue(isAt<Route.DeviceSettings>())
        // The wizard may write again.
        assertEquals(run, registrations.openRun)
        restore(consumerServer("p1").api)
        pass(6_000)
        assertEquals(progress, keptFor(run))
    }

    @Test
    fun itEndsWhenTheWizardIsLeft() = withWizard {
        val run = run
        back()
        assertTrue(isAt<Route.ConsumerMain>())
        assertNull(keptFor(run))
    }

    @Test
    fun itEndsWhenARestoreFindsNoSession() = withWizard {
        val run = run
        restore(consumerServer("p1", signedIn = false).api)
        pass(6_000)
        assertTrue(isAt<Route.Login>())
        assertNull(keptFor(run))
    }

    /** The user closed the app, so no screen is restored. */
    @Test
    fun itEndsWithAColdStart() = withApp { app ->
        app.registrations.open("run-1")
        app.registrations.save("run-1", progress)
        app.launch(consumerServer("p1").api)
        app.pass()
        assertNull(app.registrations.load("run-1"))
    }
}
