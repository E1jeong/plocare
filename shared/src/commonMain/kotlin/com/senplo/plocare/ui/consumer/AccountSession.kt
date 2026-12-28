package com.senplo.plocare.ui.consumer

import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.serverFailureMessage
import com.senplo.plocare.ui.consumer.filtercare.Visit
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestDraft
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestResult
import com.senplo.plocare.ui.consumer.mypage.ContactAddressDraft
import com.senplo.plocare.ui.consumer.support.Inquiry
import com.senplo.plocare.ui.consumer.support.InquiryCategory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal sealed interface ContactSaveResult {
    data object Saved : ContactSaveResult

    /** The server has no agreement to the privacy documents, so the user has to agree again. */
    data object ConsentRequired : ContactSaveResult

    data class Failed(val message: String) : ContactSaveResult
}

private const val CONSENT_REQUIRED = "consent_required"
private const val CONTACT_REQUIRED = "contact_required"
private const val VISIT_ALREADY_OPEN = "visit_already_open"
private const val FILTER_NOT_CURRENT = "filter_not_current"
private const val VISIT_COMPLETED = "visit_completed"

/** The user's own records. Without a [server] they live only as long as the app runs. */
internal class AccountSession(private val server: AccountServer?) {
    private val _contact = MutableStateFlow<RemoteState<ContactAddressDraft?>>(
        if (server == null) RemoteState.Ready(null) else RemoteState.Loading,
    )

    /** Null once it is known that no contact is saved. */
    val contact: StateFlow<RemoteState<ContactAddressDraft?>> = _contact.asStateFlow()

    private val contactOrder = ReadOrder()

    suspend fun loadContact() {
        if (server == null) return
        _contact.reread(contactOrder, server::contact)
    }

    /** [withConsent] is true when the user agreed to the documents on this screen. */
    suspend fun saveContact(draft: ContactAddressDraft, withConsent: Boolean): ContactSaveResult {
        val saved = try {
            if (server == null) draft else server.saveContact(draft, withConsent)
        } catch (e: ApiException) {
            if ((e as? ApiException.Status)?.reason == CONSENT_REQUIRED) return ContactSaveResult.ConsentRequired
            return ContactSaveResult.Failed(e.serverFailureMessage())
        }
        contactOrder.change()
        _contact.value = RemoteState.Ready(saved)
        return ContactSaveResult.Saved
    }

    private val _inquiries = MutableStateFlow<RemoteState<List<Inquiry>>>(RemoteState.Loading)

    /** Newest first; null without a server, where the screens show the Figma sample. */
    val inquiries: StateFlow<RemoteState<List<Inquiry>>>? = if (server == null) null else _inquiries.asStateFlow()

    private val inquiriesOrder = ReadOrder()

    suspend fun loadInquiries() {
        if (server == null) return
        _inquiries.reread(inquiriesOrder, server::inquiries)
    }

    /** Returns a message when the inquiry was not sent. */
    suspend fun sendInquiry(category: InquiryCategory, content: String): String? {
        val sent = try {
            server?.sendInquiry(category, content.trim()) ?: return null
        } catch (e: ApiException) {
            return e.serverFailureMessage()
        }
        inquiriesOrder.change()
        // Without an earlier list, the list screen reads all of them. A read can have brought the new one already.
        _inquiries.value.valueOrNull?.let { list ->
            _inquiries.value = RemoteState.Ready(listOf(sent) + list.filterNot { it.id == sent.id })
        }
        return null
    }

    /** Returns a message when the contact could not be deleted. */
    suspend fun deleteContact(): String? {
        try {
            server?.deleteContact()
        } catch (e: ApiException) {
            return e.serverFailureMessage()
        }
        contactOrder.change()
        _contact.value = RemoteState.Ready(null)
        return null
    }

    private val _visits = MutableStateFlow<RemoteState<List<Visit>>>(RemoteState.Loading)

    /** Every visit request, newest first; null without a server, where a purifier carries its local ticket. */
    val visits: StateFlow<RemoteState<List<Visit>>>? = if (server == null) null else _visits.asStateFlow()

    private val visitsOrder = ReadOrder()

    suspend fun loadVisits() {
        if (server == null) return
        _visits.reread(visitsOrder, server::visits)
    }

    /** [loadVisits] when the server is known to have changed them. */
    suspend fun loadChangedVisits() {
        visitsOrder.change()
        loadVisits()
    }

    suspend fun requestVisit(purifierId: String, draft: VisitRequestDraft): VisitRequestResult {
        val visit = try {
            checkNotNull(server).requestVisit(purifierId, draft)
        } catch (e: ApiException) {
            return when ((e as? ApiException.Status)?.reason) {
                CONTACT_REQUIRED -> VisitRequestResult.ContactRequired
                VISIT_ALREADY_OPEN -> VisitRequestResult.AlreadyOpen
                FILTER_NOT_CURRENT -> VisitRequestResult.FiltersChanged
                else -> VisitRequestResult.Failed(e.serverFailureMessage())
            }
        }
        visitsOrder.change()
        // A read can have brought the new one already.
        _visits.value.valueOrNull?.let { list ->
            _visits.value = RemoteState.Ready(listOf(visit) + list.filterNot { it.id == visit.id })
        }
        return VisitRequestResult.Sent
    }

    /** Returns a message when the visit was not cancelled. */
    suspend fun cancelVisit(id: String): String? {
        val visit = try {
            checkNotNull(server).cancelVisit(id)
        } catch (e: ApiException) {
            if ((e as? ApiException.Status)?.reason != VISIT_COMPLETED) return e.serverFailureMessage()
            loadChangedVisits()
            return "이미 끝난 방문이라 취소할 수 없어요."
        }
        visitsOrder.change()
        _visits.value.valueOrNull?.let { visits ->
            _visits.value = RemoteState.Ready(visits.map { if (it.id == id) visit else it })
        }
        return null
    }
}
