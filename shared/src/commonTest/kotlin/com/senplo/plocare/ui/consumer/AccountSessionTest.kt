package com.senplo.plocare.ui.consumer

import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.ui.consumer.mypage.ContactAddressDraft
import com.senplo.plocare.ui.consumer.mypage.ContactStatus
import com.senplo.plocare.ui.consumer.mypage.contactStatus
import com.senplo.plocare.ui.consumer.support.InquiryCategory
import com.senplo.plocare.ui.consumer.support.TermsDocument
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AccountSessionTest {
    private val version = TermsDocument.PRIVACY_CONSENT.version

    private fun contact(privacy: String = version) = """{"name":null,"phone":"01012345678","road_address":"서울 성동구 성수일로 10",
        "address_detail":null,"postcode":"04793","note":null,
        "consent":{"privacy_version":"$privacy","partner_sharing_version":"$version","agreed_at":1}}"""

    private val noContact =
        """{"name":null,"phone":null,"road_address":null,"address_detail":null,"postcode":null,"note":null,"consent":null}"""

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
        fun inquiry(id: String, status: String, answer: String) =
            """{"id":"$id","category":"sensor_app","content":"연결이 끊겨요","status":"$status","answer":$answer,"created_at":1797400000,"answered_at":null}"""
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

    @Test
    fun sampleContactStaysInTheApp() = runTest {
        val session = AccountSession(null)
        session.loadContact()
        assertEquals(ContactStatus.MISSING, contactStatus(session.contact.value))
        assertEquals(ContactSaveResult.Saved, session.saveContact(ContactAddressDraft(address = "서울"), withConsent = true))
        assertEquals("서울", session.contact.value.valueOrNull?.address)
    }
}
