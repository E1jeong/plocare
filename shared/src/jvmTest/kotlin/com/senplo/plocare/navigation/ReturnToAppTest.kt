package com.senplo.plocare.navigation

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.network.NOW
import com.senplo.plocare.ui.consumer.filtercare.encodeVisitFilterIds
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The main screen reads the server again when the user comes back to the app. */
@OptIn(ExperimentalTestApi::class)
class ReturnToAppTest {
    private val reads = listOf("GET /v1/purifiers", "GET /v1/account/contact", "GET /v1/visit-requests")

    private fun FakeServer.readCounts() = calls.toList().let { sent -> reads.map { read -> sent.count { it == read } } }

    /** Waits for [times] reads of each, and that no other one follows. */
    private fun ComposeUiTest.assertReads(app: RestoredApp, server: FakeServer, times: Int) {
        waitUntil("$times reads, not ${server.readCounts()}", 5_000) { server.readCounts().all { it >= times } }
        app.pass()
        assertEquals(List(reads.size) { times }, server.readCounts())
    }

    private var RestoredApp.tab: ConsumerTabItem
        get() = ConsumerTabItem.valueOf(main().get<String>(CONSUMER_TAB_KEY) ?: ConsumerTabItem.DASHBOARD.name)
        set(value) { main()[CONSUMER_TAB_KEY] = value.name }

    private fun RestoredApp.main() = nav.getBackStackEntry<Route.ConsumerMain>().savedStateHandle

    @Test
    fun entryReadsOnceAndEveryReturnOnceMore() = withApp { app ->
        val server = consumerServer("p1")
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain)
        assertReads(app, server, 1)
        app.background {}
        assertReads(app, server, 2)
        app.background {}
        assertReads(app, server, 3)
    }

    @Test
    fun aReturnToTheAppAboveTheMainScreenWaitsForTheMainScreen() = withApp { app ->
        val server = consumerServer("p1")
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain)
        assertReads(app, server, 1)
        app.open(Route.Faq)
        app.pass()
        app.background {}
        assertReads(app, server, 1)
        runOnIdle { app.nav.popBackStack() }
        assertReads(app, server, 2)
    }

    @Test
    fun aReturnShowsTheNewList() = withApp { app ->
        val server = consumerServer("p1")
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain)
        app.waitFor("정수기 p1")
        app.background { server.list("p2") }
        app.waitFor("정수기 p2")
        assertFalse(app.shows("정수기 p1"))
    }

    @Test
    fun aReturnWithAnExpiredSessionSendsNothingAndGoesToTheLoginOnce() = withApp { app ->
        val server = consumerServer("p1")
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain)
        assertReads(app, server, 1)
        app.visited.clear()
        val before = server.calls.toList()
        app.background { server.now = NOW + 200 }
        app.pass(6_000)
        assertTrue(app.isAt<Route.Login>())
        assertEquals(1, app.visits<Route.Login>())
        assertEquals(before, server.calls)
    }

    @Test
    fun sampleDataIsNotRead() = withApp { app ->
        app.launch(null)
        app.openFromLogin(Route.ConsumerMain)
        app.waitFor("주방")
        app.background {}
        app.pass()
        assertTrue(app.shows("주방"))
        assertTrue(app.isAt<Route.ConsumerMain>())
    }

    /** The user chose no purifier; the server lists the newest first. */
    @Test
    fun aPurifierFromAnotherPhoneDoesNotTakeThePlaceOfTheShownOne() = withApp { app ->
        val server = consumerServer("p1")
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain)
        app.waitFor("필터 p1")
        app.background { server.list("p2", "p1") }
        assertReads(app, server, 2)
        assertTrue(app.shows("필터 p1"))
        assertFalse(app.shows("필터 p2"))
    }

    @Test
    fun theTabTheChosenFilterAndTheOpenSheetStay() = withApp { app ->
        val server = consumerServer("p1")
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain)
        app.waitFor("필터 p1")
        app.tab = ConsumerTabItem.FILTER_CARE
        app.main()[CONSUMER_FILTER_IDS_KEY] = encodeIds("f-p1")
        app.waitFor("교체했어요")
        app.node("교체했어요").performScrollTo().performClick()
        app.waitFor("1개 교체 기록")

        app.background {}
        assertReads(app, server, 2)
        assertEquals(ConsumerTabItem.FILTER_CARE, app.tab)
        assertEquals(encodeIds("f-p1"), app.main()[CONSUMER_FILTER_IDS_KEY])
        assertTrue(app.shows("1개 교체 기록"))
    }

    /** Also when the read fails and no purifier is registered, where a failure otherwise takes the screen. */
    @Test
    fun theAddSheetKeepsItsInput() {
        for (status in listOf(200, 503)) withApp { app ->
            val server = consumerServer()
            app.launch(server.api)
            app.openFromLogin(Route.ConsumerMain)
            app.waitFor("등록된 정수기가 없습니다")
            app.node("정수기 추가").performClick()
            app.waitFor("정수기를 추가합니다")
            onNode(hasSetTextAction()).performTextInput("거실에 둘 것")

            app.background { if (status != 200) server.on("GET /v1/purifiers", Answer(status)) }
            assertReads(app, server, 2)
            assertTrue(app.shows("정수기를 추가합니다"), "$status")
            assertTrue(app.shows("거실에 둘 것"), "$status")
            assertEquals(status != 200, app.shows("서버에서 처리하지 못했어요"))
        }
    }

    @Test
    fun aFailedReturnWithoutAPurifierIsToldOnEveryTabThatShowsIt() {
        for (tab in listOf(ConsumerTabItem.DASHBOARD, ConsumerTabItem.FILTER_CARE, ConsumerTabItem.WATER_REPORT)) withApp { app ->
            val server = consumerServer()
            app.launch(server.api)
            app.openFromLogin(Route.ConsumerMain)
            app.tab = tab
            app.waitFor("등록된 정수기가 없습니다")
            assertReads(app, server, 1)
            app.background { server.on("GET /v1/purifiers", Answer(503)) }
            assertReads(app, server, 2)
            assertTrue(app.shows("등록된 정수기가 없습니다"), "$tab")
            assertTrue(app.shows("서버에서 처리하지 못했어요"), "$tab")
        }
    }

    @Test
    fun aFailedFirstReadStaysOnTheScreenAfterAReturnAndCanBeRetried() = withApp { app ->
        val server = consumerServer("p1")
        val list = server.answers.getValue("GET /v1/purifiers").first()
        server.on("GET /v1/purifiers", Answer(503))
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain)
        app.waitFor("서버에서 처리하지 못했어요")
        app.background {}
        assertReads(app, server, 2)
        assertTrue(app.shows("서버에서 처리하지 못했어요"))
        assertFalse(app.shows("등록된 정수기가 없습니다"))

        server.on("GET /v1/purifiers", list)
        // The whole text: the message contains the words too.
        onNodeWithText("다시 시도").performClick()
        app.waitFor("필터 p1")
        assertFalse(app.shows("서버에서 처리하지 못했어요"))
    }

    private fun encodeIds(vararg ids: String) = encodeVisitFilterIds(ids.toList())
}
