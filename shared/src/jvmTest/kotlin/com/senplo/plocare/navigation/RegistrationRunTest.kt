package com.senplo.plocare.navigation

import androidx.compose.ui.test.ExperimentalTestApi
import com.senplo.plocare.network.RegistrationProgress
import kotlin.test.Test
import kotlin.test.assertEquals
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
        runOnIdle { app.registrations.save("run-1", progress) }
        app.block()
    }

    @Test
    fun itStaysBelowTheFlowTestAndAfterARestore() = withWizard {
        open(Route.FlowTest("USER", "none", "주방"))
        pass()
        assertEquals(progress, registrations.load("run-1"))
        restore(consumerServer("p1").api)
        pass(6_000)
        assertTrue(isAt<Route.FlowTest>())
        assertEquals(progress, registrations.load("run-1"))
        back()
        assertTrue(isAt<Route.DeviceSettings>())
        restore(consumerServer("p1").api)
        pass(6_000)
        assertEquals(progress, registrations.load("run-1"))
    }

    @Test
    fun itEndsWhenTheWizardIsLeft() = withWizard {
        back()
        assertTrue(isAt<Route.ConsumerMain>())
        assertNull(registrations.load("run-1"))
    }

    @Test
    fun itEndsWhenARestoreFindsNoSession() = withWizard {
        restore(consumerServer("p1", signedIn = false).api)
        pass(6_000)
        assertTrue(isAt<Route.Login>())
        assertNull(registrations.load("run-1"))
    }

    /** The user closed the app, so no screen is restored. */
    @Test
    fun itEndsWithAColdStart() = withApp { app ->
        app.registrations.save("run-1", progress)
        app.launch(consumerServer("p1").api)
        app.pass()
        assertNull(app.registrations.load("run-1"))
    }
}
