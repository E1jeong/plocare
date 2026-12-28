package com.senplo.plocare.navigation

import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.senplo.plocare.network.Answer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A Partner opens the inquiry screen of the Consumer, but has no Consumer main screen and no server account. */
@OptIn(ExperimentalTestApi::class)
class PartnerInquiryTest {
    private enum class Entry { MY_PAGE, CENTER }

    private fun RestoredApp.click(text: String) {
        waitFor(text)
        node(text).performClick()
        pass()
    }

    private fun RestoredApp.openInquiry(entry: Entry) {
        when (entry) {
            Entry.MY_PAGE -> {
                nav.getBackStackEntry<Route.PartnerMain>().savedStateHandle[PARTNER_TAB_KEY] = PartnerTab.MY.name
                waitFor("1:1 문의 • 약관")
                node("1:1 문의 • 약관").performScrollTo()
                click("1:1 문의 • 약관")
            }
            Entry.CENTER -> {
                open(Route.PartnerCenter)
                click("1:1 문의")
            }
        }
        assertTrue(isAt<Route.Inquiry>(), "$entry")
    }

    private fun ComposeUiTest.back(app: RestoredApp) {
        onNodeWithContentDescription("뒤로").performClick()
        app.pass()
    }

    private fun ComposeUiTest.writeInquiry(app: RestoredApp) {
        app.click("기타")
        onNode(hasSetTextAction()).performTextInput("시험 문의")
        onNodeWithText("문의 남기기").performClick()
        app.pass()
    }

    private fun ComposeUiTest.assertBackLeadsToThePartner(app: RestoredApp, entry: Entry) {
        back(app)
        assertTrue(if (entry == Entry.CENTER) app.isAt<Route.PartnerCenter>() else app.isAt<Route.PartnerMain>())
    }

    @Test
    fun withoutAServerThePartnerSeesTheSample() {
        for (entry in Entry.entries) withApp { app ->
            app.launch(null)
            app.openFromLogin(Route.PartnerMain)
            app.openInquiry(entry)
            assertBackLeadsToThePartner(app, entry)

            app.click("1:1 문의")
            writeInquiry(app)
            assertTrue(app.isAt<Route.MyInquiries>())
            app.waitFor("내가 남긴 문의")
            app.node("자주 묻는 질문").performScrollTo()
            app.click("자주 묻는 질문")
            assertTrue(app.isAt<Route.Faq>())
        }
    }

    private fun assertUnavailable(signedIn: Boolean) {
        for (entry in Entry.entries) withApp { app ->
            val server = consumerServer("p1", signedIn = signedIn)
            app.launch(server.api)
            if (signedIn) {
                // Back from the Consumer main screen leads to the login, with the session kept.
                app.openFromLogin(Route.ConsumerMain)
                runOnIdle { app.nav.popBackStack() }
                app.open(Route.PartnerMain)
            } else {
                app.openFromLogin(Route.PartnerMain)
            }
            app.pass()
            server.calls.clear()

            app.openInquiry(entry)
            app.waitFor("파트너 1:1 문의는 아직 준비 중이에요")
            assertFalse(app.shows("문의 남기기"))
            assertFalse(app.shows("내 문의"))
            app.click("이용약관")
            assertTrue(app.isAt<Route.Terms>())
            back(app)

            app.restore(server.api)
            app.pass()
            app.waitFor("파트너 1:1 문의는 아직 준비 중이에요")
            assertBackLeadsToThePartner(app, entry)
            assertEquals(emptyList(), server.calls)
        }
    }

    @Test
    fun withAServerThePartnerCannotSend() = assertUnavailable(signedIn = false)

    @Test
    fun aStoredConsumerSessionIsNotUsedForThePartner() = assertUnavailable(signedIn = true)

    @Test
    fun consumerStillSendsAndReadsInquiries() = withApp { app ->
        val server = consumerServer("p1").apply {
            on("POST /v1/inquiries", Answer(201, """{"id":"i1","category":"other","content":"시험 문의","status":"received","answer":null,"created_at":1797300000}"""))
        }
        app.launch(server.api)
        app.openFromLogin(Route.ConsumerMain, Route.Faq, Route.Inquiry)
        writeInquiry(app)
        assertTrue(app.isAt<Route.MyInquiries>())
        assertEquals(1, server.calls.count { it == "POST /v1/inquiries" })
        assertTrue("GET /v1/inquiries" in server.calls)
    }
}
