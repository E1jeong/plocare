package com.senplo.plocare.navigation

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.FakeServer
import kotlinx.coroutines.Job
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** NAV-01: Android restores a screen above the main screen, which reads the server's data and is then not shown. */
@OptIn(ExperimentalTestApi::class)
class RestoredPurifierScreenTest {
    /** Opens the visit request with the button of the filter tab. */
    private fun RestoredApp.bookVisit(server: FakeServer) {
        launch(server.api)
        openFromLogin(Route.ConsumerMain)
        nav.getBackStackEntry<Route.ConsumerMain>().savedStateHandle[CONSUMER_TAB_KEY] = ConsumerTabItem.FILTER_CARE.name
        waitFor("방문예약")
        node("방문예약").performScrollTo().performClick()
        waitFor(FILTERS)
        pass()
    }

    @Test
    fun restoredVisitRequestLoadsThePurifierAndTheContact() = withApp { app ->
        app.bookVisit(consumerServer("p1"))
        app.node("필터 p1").performClick().assertIsOn()

        val server = consumerServer("p1").apply { gate = Job() }
        app.restore(server.api)
        app.pass()
        assertTrue(app.shows(TITLE))
        assertFalse(app.shows(FILTERS))

        (server.gate as Job).cancel()
        app.waitFor(FILTERS)
        app.waitFor("시험로 1")
        // What the user chose before is still there.
        app.node("필터 p1").assertIsOn()
        assertEquals(1, server.calls.count { it == "GET /v1/purifiers" })
    }

    @Test
    fun restoredVisitRequestShowsAFailedLoadAndRetries() = withApp { app ->
        app.bookVisit(consumerServer("p1"))
        val server = consumerServer("p1").apply { offline = true }
        app.restore(server.api)
        app.waitFor("서버에 연결하지 못했어요")
        assertTrue(app.shows(TITLE))

        server.offline = false
        app.node("다시 시도").performClick()
        app.waitFor(FILTERS)
        app.waitFor("시험로 1")
    }

    @Test
    fun restoredVisitRequestRetriesByItself() = withApp { app ->
        app.bookVisit(consumerServer("p1"))
        val server = consumerServer("p1").apply { on("GET /v1/purifiers", Answer(503), *answers.getValue("GET /v1/purifiers").toTypedArray()) }
        app.restore(server.api)
        app.waitFor("다시 시도")
        app.pass(6_000)
        app.waitFor(FILTERS)
    }

    @Test
    fun restoredVisitRequestOfARemovedPurifierShowsNoOtherOne() {
        for (left in listOf(emptyArray(), arrayOf("p2"))) withApp { app ->
            // The user never chose p1; it is the first of the list.
            app.bookVisit(consumerServer("p1", *left))
            app.restore(consumerServer(*left).api)
            app.waitFor(PURIFIER_GONE_MESSAGE)
            assertFalse(app.shows("필터 p2"))

            app.node("방문 케어 예약").performClick()
            app.pass()
            assertTrue(app.isAt<Route.ConsumerMain>())
        }
    }

    @Test
    fun restoredContactScreensLoadTheContact() {
        for (route in listOf(Route.ContactAddress, Route.ProfileEdit)) withApp { app ->
            app.launch(consumerServer("p1").api)
            app.openFromLogin(Route.ConsumerMain, route)
            app.waitFor("시험로 1")
            app.restore(consumerServer("p1").api)
            app.waitFor("시험로 1")
        }
    }

    /** The purchase screen has the same gap, but nothing opens it with an account: its button is off (BP-01). */
    @Test
    fun purchaseCannotBeOpenedWithAnAccount() = withApp { app ->
        app.launch(consumerServer("p1").api)
        app.openFromLogin(Route.ConsumerMain)
        app.nav.getBackStackEntry<Route.ConsumerMain>().savedStateHandle[CONSUMER_TAB_KEY] = ConsumerTabItem.FILTER_CARE.name
        app.waitFor("준비 중")
        app.node("준비 중").performScrollTo().performClick()
        app.pass()
        assertTrue(app.isAt<Route.ConsumerMain>())
    }

    @Test
    fun restoredSampleScreensStay() {
        for (route in listOf(Route.VisitRequest(), Route.FilterPurchase())) withApp { app ->
            app.launch(null)
            app.openFromLogin(Route.ConsumerMain, route)
            val text = if (route is Route.VisitRequest) FILTERS else "필터 선택"
            app.waitFor(text)
            app.restore(null)
            app.waitFor(text)
        }
    }

    private companion object {
        const val TITLE = "방문 케어 예약"
        const val FILTERS = "교체할 필터"
    }
}
