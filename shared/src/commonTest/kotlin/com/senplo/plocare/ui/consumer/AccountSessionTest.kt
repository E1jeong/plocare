package com.senplo.plocare.ui.consumer

import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.ui.consumer.filtercare.VisitPreference
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestDraft
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestResult
import com.senplo.plocare.ui.consumer.filtercare.VisitStatus
import com.senplo.plocare.ui.consumer.filtercare.VisitTimeWindow
import com.senplo.plocare.ui.consumer.filtercare.openVisit
import com.senplo.plocare.ui.consumer.mypage.ContactAddressDraft
import com.senplo.plocare.ui.consumer.mypage.ContactStatus
import com.senplo.plocare.ui.consumer.mypage.VisitSummary
import com.senplo.plocare.ui.consumer.mypage.contactStatus
import com.senplo.plocare.ui.consumer.mypage.visitSummary
import com.senplo.plocare.ui.consumer.support.InquiryCategory
import com.senplo.plocare.ui.consumer.support.TermsDocument
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.datetime.LocalDate

class AccountSessionTest {
    private val version = TermsDocument.PRIVACY_CONSENT.version

    private fun contact(privacy: String = version) = """{"name":null,"phone":"01012345678","road_address":"서울 성동구 성수일로 10",
        "address_detail":null,"postcode":"04793","note":null,
        "consent":{"privacy_version":"$privacy","partner_sharing_version":"$version","agreed_at":1}}"""

    private val noContact =
        """{"name":null,"phone":null,"road_address":null,"address_detail":null,"postcode":null,"note":null,"consent":null}"""

    private fun inquiry(id: String, status: String, answer: String) =
        """{"id":"$id","category":"sensor_app","content":"연결이 끊겨요","status":"$status","answer":$answer,"created_at":1797400000,"answered_at":null}"""

    private fun conflict(code: String) = Answer(409, """{"statusCode":409,"error":"Conflict","message":"x","code":"$code"}""")

    private fun session(server: FakeServer) = AccountSession(AccountServer(server.api))

    @Test
    fun contactIsReadAndAnOldConsentIsAskedAgain() = runTest {
        val server = FakeServer()
        server.on("GET /v1/account/contact", Answer(500), Answer(200, noContact), Answer(200, contact()), Answer(200, contact("old")), Answer(500))
        val session = session(server)
        assertEquals(ContactStatus.LOADING, contactStatus(session.contact.value))
        session.loadContact()
        assertEquals(ContactStatus.FAILED, contactStatus(session.contact.value))
        session.loadContact()
        assertEquals(ContactStatus.MISSING, contactStatus(session.contact.value))
        session.loadContact()
        val saved = assertNotNull(session.contact.value.valueOrNull)
        assertEquals("01012345678", saved.phoneDigits)
        assertEquals("04793", saved.postcode)
        assertTrue(saved.hasConsents)
        session.loadContact()
        assertFalse(assertNotNull(session.contact.value.valueOrNull).hasConsents)
        // A failed reread keeps the contact.
        session.loadContact()
        assertEquals(ContactStatus.SAVED, contactStatus(session.contact.value))
        assertTrue("0101234" !in saved.toString())
    }

    @Test
    fun savedContactSendsConsentVersionsOnlyWithANewAgreement() = runTest {
        val server = FakeServer()
        server.on("PATCH /v1/account/contact", conflict("consent_required"), Answer(200, contact()), Answer(503))
        server.on("DELETE /v1/account/contact", Answer(500), Answer(204))
        val session = session(server)
        val draft = ContactAddressDraft(phoneDigits = "01012345678", address = " 서울 성동구 성수일로 10 ", postcode = "04793")

        assertEquals(ContactSaveResult.ConsentRequired, session.saveContact(draft, withConsent = false))
        // Emptied fields are cleared on the server.
        assertEquals(
            """{"name":null,"phone":"01012345678","road_address":"서울 성동구 성수일로 10","address_detail":null,""" +
                """"postcode":"04793","note":null}""",
            server.bodies["PATCH /v1/account/contact"],
        )
        assertEquals(ContactSaveResult.Saved, session.saveContact(draft, withConsent = true))
        assertTrue(
            server.bodies.getValue("PATCH /v1/account/contact")
                .endsWith(""""consent":{"privacy_version":"$version","partner_sharing_version":"$version"}}"""),
        )
        assertIs<ContactSaveResult.Failed>(session.saveContact(draft, withConsent = true))
        assertEquals(ContactStatus.SAVED, contactStatus(session.contact.value))

        assertNotNull(session.deleteContact())
        assertEquals(ContactStatus.SAVED, contactStatus(session.contact.value))
        assertNull(session.deleteContact())
        assertEquals(ContactStatus.MISSING, contactStatus(session.contact.value))
    }

    @Test
    fun sentInquiryIsListedAndAnswersShow() = runTest {
        val server = FakeServer()
        server.on("GET /v1/inquiries", Answer(503), Answer(200, "[${inquiry("i1", "answered", "\"전원을 확인해 주세요\"")}]"))
        server.on("POST /v1/inquiries", Answer(500), Answer(201, inquiry("i2", "received", "null")))
        val session = session(server)
        session.loadInquiries()
        assertIs<RemoteState.Failed>(session.inquiries?.value)
        session.loadInquiries()

        assertNotNull(session.sendInquiry(InquiryCategory.SENSOR_APP, "연결이 끊겨요"))
        assertNull(session.sendInquiry(InquiryCategory.SENSOR_APP, " 연결이 끊겨요\n"))
        assertEquals("""{"category":"sensor_app","content":"연결이 끊겨요"}""", server.bodies["POST /v1/inquiries"])
        val listed = assertNotNull(session.inquiries?.value?.valueOrNull)
        assertEquals(listOf("접수됨", "답변 완료"), listed.map { it.statusLabel })
        assertEquals("전원을 확인해 주세요", listed.last().answer)
        // Without an account the screens show samples, and sending stays local.
        assertNull(AccountSession(null).inquiries)
        assertNull(AccountSession(null).sendInquiry(InquiryCategory.OTHER, "x"))
    }

    private fun visit(id: String, status: String, purifier: String = "\"p1\"") =
        """{"id":"$id","status":"$status","purifier_id":$purifier,"purifier_nickname":"주방","model_code":null,
        "filters":[{"stage":1,"name":"세디먼트","filter_type":"sediment"}],
        "preferences":[{"date":"2026-12-22","window":"afternoon"},{"date":"2026-12-23","window":"morning"}],
        "contact":null,"created_at":1797400000,"cancelled_at":null}"""

    private val visitDraft = VisitRequestDraft(
        contact = "010-****-5678",
        address = "서울",
        selectedFilterIds = setOf("f1", "f2"),
        preferences = listOf(
            VisitPreference(LocalDate(2026, 12, 22), VisitTimeWindow.AFTERNOON),
            VisitPreference(LocalDate(2026, 12, 23), VisitTimeWindow.MORNING),
        ),
    )

    @Test
    fun visitIsRequestedShownAndCancelled() = runTest {
        val server = FakeServer()
        server.on("GET /v1/visit-requests", Answer(200, "[${visit("v1", "cancelled")}]"), Answer(200, "[${visit("v2", "completed")}]"))
        server.on("POST /v1/visit-requests", Answer(201, visit("v2", "requested")))
        server.on("POST /v1/visit-requests/v2/cancel", Answer(500), Answer(200, visit("v2", "cancelled")), conflict("visit_completed"))
        val session = session(server)
        assertEquals("확인 중", visitSummary(session.visits?.value).title)
        session.loadVisits()
        assertEquals(VisitSummary.None, visitSummary(session.visits?.value))

        assertEquals(VisitRequestResult.Sent, session.requestVisit("p1", visitDraft))
        assertEquals(
            """{"purifier_id":"p1","filter_ids":["f1","f2"],"preferences":[{"date":"2026-12-22","window":"afternoon"},""" +
                """{"date":"2026-12-23","window":"morning"}]}""",
            server.bodies["POST /v1/visit-requests"],
        )
        assertEquals(VisitSummary("요청 접수", "희망 12월 22일(화) 오후"), visitSummary(session.visits?.value))
        val visits = assertNotNull(session.visits?.value?.valueOrNull)
        assertEquals("v2", visits.openVisit("p1")?.id)
        assertNull(visits.openVisit("p2"))

        assertNotNull(session.cancelVisit("v2"))
        assertEquals("요청 접수", visitSummary(session.visits?.value).title)
        assertNull(session.cancelVisit("v2"))
        assertEquals(VisitSummary.None, visitSummary(session.visits?.value))
        // A visit that took place meanwhile is read again.
        assertNotNull(session.cancelVisit("v2"))
        assertEquals(VisitStatus.COMPLETED, session.visits?.value?.valueOrNull?.single()?.status)
    }

    @Test
    fun everyVisitRefusalIsToldApart() = runTest {
        val server = FakeServer()
        server.on(
            "POST /v1/visit-requests",
            conflict("contact_required"), conflict("visit_already_open"), conflict("filter_not_current"),
            conflict("something_new"), Answer(409, "no json"), Answer(400),
        )
        val session = session(server)
        assertEquals(VisitRequestResult.ContactRequired, session.requestVisit("p1", visitDraft))
        assertEquals(VisitRequestResult.AlreadyOpen, session.requestVisit("p1", visitDraft))
        assertEquals(VisitRequestResult.FiltersChanged, session.requestVisit("p1", visitDraft))
        repeat(3) { assertIs<VisitRequestResult.Failed>(session.requestVisit("p1", visitDraft)) }
    }

    @Test
    fun sampleContactStaysInTheApp() = runTest {
        val session = AccountSession(null)
        session.loadContact()
        assertEquals(ContactStatus.MISSING, contactStatus(session.contact.value))
        assertEquals(ContactSaveResult.Saved, session.saveContact(ContactAddressDraft(address = "서울"), withConsent = true))
        assertEquals("서울", session.contact.value.valueOrNull?.address)
    }

    /** Starts [read] twice; the first one takes its answer and ends last. */
    private suspend fun TestScope.overlap(server: FakeServer, call: String, read: suspend () -> Unit) {
        val held = server.holdNext(call)
        val late = launch { read() }
        held.arrived.await()
        read()
        held.release.complete(Unit)
        late.join()
    }

    @Test
    fun aLateOlderReadDoesNotReplaceTheContactOrTheVisits() = runTest {
        val server = FakeServer()
        val session = session(server)
        // The older read brings an old value, then fails.
        for (late in listOf(Answer(200, noContact), Answer(500))) {
            server.on("GET /v1/account/contact", Answer(200, contact()), late)
            overlap(server, "GET /v1/account/contact") { session.loadContact() }
            assertEquals(ContactStatus.SAVED, contactStatus(session.contact.value))
        }
        for (late in listOf(Answer(200, "[]"), Answer(500))) {
            server.on("GET /v1/visit-requests", Answer(200, "[${visit("v1", "requested")}]"), late)
            overlap(server, "GET /v1/visit-requests") { session.loadVisits() }
            assertEquals(1, session.visits!!.value.valueOrNull?.size)
        }
    }

    /** The first reads overlap, and the older one fails last. */
    @Test
    fun aLateFailureDoesNotHideTheFirstContact() = runTest {
        val server = FakeServer()
        val session = session(server)
        server.on("GET /v1/account/contact", Answer(200, contact()), Answer(500))
        overlap(server, "GET /v1/account/contact") { session.loadContact() }
        assertEquals(ContactStatus.SAVED, contactStatus(session.contact.value))
    }

    @Test
    fun overlappingReadsThatEndInTheirOrderBringTheLastContact() = runTest {
        val server = FakeServer()
        val session = session(server)
        server.on("GET /v1/account/contact", Answer(200, noContact), Answer(200, contact()))
        val first = server.holdNext("GET /v1/account/contact")
        val older = launch { session.loadContact() }
        first.arrived.await()
        val second = server.holdNext("GET /v1/account/contact")
        val newer = launch { session.loadContact() }
        second.arrived.await()
        first.release.complete(Unit)
        older.join()
        assertEquals(ContactStatus.MISSING, contactStatus(session.contact.value))
        second.release.complete(Unit)
        newer.join()
        assertEquals(ContactStatus.SAVED, contactStatus(session.contact.value))
    }

    /**
     * [change] succeeds while the read [call] waits. The read gets the answer from [before] the change, and when it asks
     * again, the one from [after] it or a failure. Both with and without a value that was read earlier.
     */
    private fun changeDuringRead(
        call: String,
        before: String,
        after: String,
        load: suspend AccountSession.() -> Unit,
        change: suspend AccountSession.(FakeServer) -> Unit,
        check: (AccountSession, hint: String) -> Unit,
    ) = runTest {
        for (loaded in listOf(true, false)) for (repeated in listOf(Answer(200, after), Answer(500))) {
            // Without a value and with a failure there is nothing to show but the failure.
            if (!loaded && repeated.status == 500) continue
            val server = FakeServer()
            val session = session(server)
            server.on(call, Answer(200, before))
            if (loaded) session.load()
            val held = server.holdNext(call)
            val read = launch { session.load() }
            held.arrived.await()
            session.change(server)
            server.on(call, Answer(200, before), repeated)
            held.release.complete(Unit)
            read.join()
            check(session, "loaded $loaded, then ${repeated.status}")
        }
    }

    @Test
    fun aRequestedVisitStaysAfterAnOlderRead() = changeDuringRead(
        "GET /v1/visit-requests", "[]", "[${visit("v1", "requested")}]", { loadVisits() },
        change = {
            it.on("POST /v1/visit-requests", Answer(201, visit("v1", "requested")))
            assertEquals(VisitRequestResult.Sent, requestVisit("p1", visitDraft))
        },
    ) { session, hint -> assertEquals(listOf("v1"), session.visits!!.value.valueOrNull?.map { it.id }, hint) }

    @Test
    fun aCancelledVisitStaysCancelledAfterAnOlderRead() = changeDuringRead(
        "GET /v1/visit-requests", "[${visit("v1", "requested")}]", "[${visit("v1", "cancelled")}]", { loadVisits() },
        change = {
            it.on("POST /v1/visit-requests/v1/cancel", Answer(200, visit("v1", "cancelled")))
            assertNull(cancelVisit("v1"))
        },
    ) { session, hint -> assertEquals(VisitStatus.CANCELLED, session.visits!!.value.valueOrNull?.single()?.status, hint) }

    @Test
    fun aSavedContactStaysAfterAnOlderRead() = changeDuringRead(
        "GET /v1/account/contact", noContact, contact(), { loadContact() },
        change = {
            it.on("PATCH /v1/account/contact", Answer(200, contact()))
            assertEquals(ContactSaveResult.Saved, saveContact(ContactAddressDraft(phoneDigits = "01012345678"), withConsent = true))
        },
    ) { session, hint -> assertEquals(ContactStatus.SAVED, contactStatus(session.contact.value), hint) }

    @Test
    fun aDeletedContactStaysDeletedAfterAnOlderRead() = changeDuringRead(
        "GET /v1/account/contact", contact(), noContact, { loadContact() },
        change = {
            it.on("DELETE /v1/account/contact", Answer(204))
            assertNull(deleteContact())
        },
    ) { session, hint -> assertEquals(ContactStatus.MISSING, contactStatus(session.contact.value), hint) }

    @Test
    fun aSentInquiryStaysAfterAnOlderRead() = changeDuringRead(
        "GET /v1/inquiries", "[]", "[${inquiry("i1", "received", "null")}]", { loadInquiries() },
        change = {
            it.on("POST /v1/inquiries", Answer(201, inquiry("i1", "received", "null")))
            assertNull(sendInquiry(InquiryCategory.OTHER, "x"))
        },
    ) { session, hint -> assertEquals(1, session.inquiries!!.value.valueOrNull?.size, hint) }

    /** The first read is repeated after a change, and that fails. */
    @Test
    fun aRepeatedFirstReadThatFailsIsToldAndNotLeftLoading() = runTest {
        val server = FakeServer()
        val session = session(server)
        val held = server.holdNext("GET /v1/visit-requests")
        val read = launch { session.loadVisits() }
        held.arrived.await()
        server.on("POST /v1/visit-requests", Answer(201, visit("v1", "requested")))
        assertEquals(VisitRequestResult.Sent, session.requestVisit("p1", visitDraft))
        server.on("GET /v1/visit-requests", Answer(200, "[]"), Answer(500))
        held.release.complete(Unit)
        read.join()
        assertIs<RemoteState.Failed>(session.visits!!.value)
    }

    /** A read brings the new entry before the answer to the request arrives. */
    @Test
    fun aNewEntryIsListedOnce() = runTest {
        val server = FakeServer()
        val session = session(server)
        server.on("GET /v1/visit-requests", Answer(200, "[${visit("v1", "requested")}]"))
        server.on("POST /v1/visit-requests", Answer(201, visit("v1", "requested")))
        session.loadVisits()
        session.requestVisit("p1", visitDraft)
        assertEquals(1, session.visits!!.value.valueOrNull?.size)

        server.on("GET /v1/inquiries", Answer(200, "[${inquiry("i1", "received", "null")}]"))
        server.on("POST /v1/inquiries", Answer(201, inquiry("i1", "received", "null")))
        session.loadInquiries()
        session.sendInquiry(InquiryCategory.OTHER, "x")
        assertEquals(1, session.inquiries!!.value.valueOrNull?.size)
    }
}
