package com.senplo.plocare.navigation

import androidx.compose.ui.test.ExperimentalTestApi
import com.russhwolf.settings.MapSettings
import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.auth.SessionStore
import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.network.NOW
import com.senplo.plocare.network.PloCareApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** NAV-02: the app starts, also from a saved state, with and without a session. */
@OptIn(ExperimentalTestApi::class)
class RestoredSessionTest {
    private val consumerScreens = listOf(
        Route.VisitRequest(),
        Route.DeviceSettings.consumer("p1"),
        Route.FlowTest("USER", "none", "정수기 p1", "p1"),
        Route.ProfileEdit,
        Route.Faq,
    )

    private fun RestoredApp.assertAtLoginOnce(hint: Any? = null) {
        assertTrue(isAt<Route.Login>(), "$hint -> ${nav.currentDestination}")
        assertEquals(1, visits<Route.Login>(), "$hint")
        assertNull(nav.previousBackStackEntry, "$hint")
    }

    private fun assertRestoreGoesToLogin(signedOut: () -> FakeServer) {
        for (route in listOf(null) + consumerScreens) withApp { app ->
            app.launch(consumerServer("p1").api)
            app.openFromLogin(Route.ConsumerMain)
            route?.let { app.open(it) }

            val server = signedOut()
            app.restore(server.api)
            app.pass(6_000)
            app.assertAtLoginOnce(route)
            assertEquals(emptyList(), server.calls)
        }
    }

    @Test
    fun restoreWithoutASessionGoesToTheLogin() = assertRestoreGoesToLogin { consumerServer("p1", signedIn = false) }

    @Test
    fun restoreWithAnExpiredSessionGoesToTheLogin() = assertRestoreGoesToLogin {
        val settings = MapSettings()
        SessionStore(settings) { NOW - 100 }.save(AppSession("old", NOW - 10))
        FakeServer(settings, signedIn = false)
    }

    @Test
    fun coldStartWithoutASessionShowsTheSplashThenTheLoginOnce() = withApp { app ->
        app.launch(consumerServer(signedIn = false).api)
        assertTrue(app.isAt<Route.Splash>())
        app.pass(10_000)
        app.assertAtLoginOnce()
        assertEquals(2, app.visited.size)
    }

    @Test
    fun coldStartWithASessionOpensTheMainScreen() = withApp { app ->
        app.launch(consumerServer("p1").api)
        app.pass(10_000)
        assertTrue(app.isAt<Route.ConsumerMain>())
        assertEquals(0, app.visits<Route.Login>())
    }

    @Test
    fun sessionThatEndsInUseGoesToTheLoginOnce() = withApp { app ->
        val server = consumerServer("p1")
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain, Route.Faq)
        app.visited.clear()
        runOnIdle { server.sessions.clear() }
        app.pass()
        app.assertAtLoginOnce()
    }

    @Test
    fun restoreWithASessionTheServerRefusesGoesToTheLoginOnce() = withApp { app ->
        app.launch(consumerServer("p1").api)
        app.openFromLogin(Route.ConsumerMain, Route.DeviceSettings.consumer("p1"))
        app.restore(consumerServer("p1").apply { on("GET /v1/purifiers", Answer(401)) }.api)
        app.pass(6_000)
        app.assertAtLoginOnce()
    }

    @Test
    fun restoreWithASessionStaysOnItsScreen() {
        for (route in consumerScreens) withApp { app ->
            app.launch(consumerServer("p1").api)
            app.openFromLogin(Route.ConsumerMain, route)
            val before = app.nav.currentDestination?.route
            app.restore(consumerServer("p1").api)
            app.pass(6_000)
            assertEquals(before, app.nav.currentDestination?.route)
            assertEquals(0, app.visits<Route.Login>(), "$route")
        }
    }

    private fun assertStays(api: () -> PloCareApi?, vararg routes: Route) = withApp { app ->
        app.launch(api())
        app.openFromLogin(*routes)
        val before = app.nav.currentDestination?.route
        app.restore(api())
        app.pass(6_000)
        assertEquals(before, app.nav.currentDestination?.route)
        assertEquals(0, app.visits<Route.Login>(), "${routes.toList()}")
    }

    @Test
    fun sampleScreensWithoutAServerStay() {
        assertStays({ null }, Route.ConsumerMain, Route.DeviceSettings.consumer("kitchen"))
        assertStays({ null }, Route.PartnerMain, Route.StockLog)
    }

    /** A Partner has no server session, also when the app has a server. */
    @Test
    fun partnerScreensStayWithoutASession() {
        val api = { consumerServer(signedIn = false).api }
        assertStays(api, Route.PartnerMain)
        assertStays(api, Route.PartnerMain, Route.DeviceSettings.partner("c1", "kitchen"))
        assertStays(api, Route.PartnerSignup)
    }
}
