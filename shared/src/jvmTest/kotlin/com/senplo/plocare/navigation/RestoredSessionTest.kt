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

    /** Android ended only the activity: the process keeps its session store, whose session expired meanwhile. */
    @Test
    fun restoreInTheSameProcessAfterTheExpiryGoesToTheLogin() {
        val withoutServerCall = listOf(Route.Faq, Route.Terms("SERVICE"), Route.Inquiry)
        for (route in withoutServerCall + Route.VisitRequest()) withApp { app ->
            val server = consumerServer("p1")
            app.launch(server.api)
            app.openFromLogin(Route.ConsumerMain, route)
            server.now = NOW + 200
            app.restore(server.api)
            app.pass(6_000)
            app.assertAtLoginOnce(route)
        }
    }

    @Test
    fun restoreInTheSameProcessWithAValidSessionStays() {
        val server = consumerServer("p1")
        for (route in listOf(Route.Faq, Route.Terms("SERVICE"), Route.Inquiry)) assertStays({ server.api }, Route.ConsumerMain, route)
    }

    /** NAV-04: Android kept the activity, so nothing is restored. */
    @Test
    fun returnFromTheBackgroundAfterTheExpiryGoesToTheLogin() {
        for (route in listOf(Route.Faq, Route.Terms("SERVICE"), Route.Inquiry)) withApp { app ->
            val server = consumerServer("p1")
            app.launch(server.api)
            app.openFromLogin(Route.ConsumerMain, route)
            app.visited.clear()
            app.background { server.now = NOW + 200 }
            app.pass(6_000)
            app.assertAtLoginOnce(route)
        }
    }

    @Test
    fun returnFromTheBackgroundWithAValidSessionStays() = withApp { app ->
        val server = consumerServer("p1")
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain, Route.Faq)
        app.background {}
        app.pass(6_000)
        assertTrue(app.isAt<Route.Faq>())
    }

    @Test
    fun partnerScreenStaysAfterTheBackgroundWhenAConsumerSessionExpired() = withApp { app ->
        val server = consumerServer()
        app.launch(server.api)
        app.openFromLogin(Route.PartnerMain, Route.StockLog)
        app.background { server.now = NOW + 200 }
        app.pass(6_000)
        assertTrue(app.isAt<Route.StockLog>())
    }

    /** A consumer session that ended says nothing about a Partner. */
    @Test
    fun partnerScreensStayWhenAConsumerSessionExpired() = withApp { app ->
        val server = consumerServer()
        app.launch(server.api)
        app.openFromLogin(Route.PartnerMain, Route.StockLog)
        server.now = NOW + 200
        val before = app.nav.currentDestination?.route
        app.restore(server.api)
        app.pass(6_000)
        assertEquals(before, app.nav.currentDestination?.route)
        assertEquals(0, app.visits<Route.Login>())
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
