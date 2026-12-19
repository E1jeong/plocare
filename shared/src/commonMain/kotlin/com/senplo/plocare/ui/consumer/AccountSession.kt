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

    suspend fun loadContact() {
        if (server == null) return
        if (_contact.value is RemoteState.Failed) _contact.value = RemoteState.Loading
        _contact.value = _contact.value.reread(server::contact)
    }

    /** [withConsent] is true when the user agreed to the documents on this screen. */
    suspend fun saveContact(draft: ContactAddressDraft, withConsent: Boolean): ContactSaveResult {
        _contact.value = RemoteState.Ready(
            try {
                if (server == null) draft else server.saveContact(draft, withConsent)
            } catch (e: ApiException) {
                if ((e as? ApiException.Status)?.reason == CONSENT_REQUIRED) return ContactSaveResult.ConsentRequired
                return ContactSaveResult.Failed(e.serverFailureMessage())
            },
        )
        return ContactSaveResult.Saved
    }

    private val _inquiries = MutableStateFlow<RemoteState<List<Inquiry>>>(RemoteState.Loading)

    /** Newest first; null without a server, where the screens show the Figma sample. */
    val inquiries: StateFlow<RemoteState<List<Inquiry>>>? = if (server == null) null else _inquiries.asStateFlow()

    suspend fun loadInquiries() {
        if (server == null) return
        if (_inquiries.value is RemoteState.Failed) _inquiries.value = RemoteState.Loading
        _inquiries.value = _inquiries.value.reread(server::inquiries)
    }

    /** Returns a message when the inquiry was not sent. */
    suspend fun sendInquiry(category: InquiryCategory, content: String): String? {
        val sent = try {
            server?.sendInquiry(category, content.trim()) ?: return null
        } catch (e: ApiException) {
            return e.serverFailureMessage()
        }
        // Without an earlier list, the list screen reads all of them.
        _inquiries.value.valueOrNull?.let { _inquiries.value = RemoteState.Ready(listOf(sent) + it) }
        return null
    }

    /** Returns a message when the contact could not be deleted. */
    suspend fun deleteContact(): String? {
        try {
            server?.deleteContact()
        } catch (e: ApiException) {
            return e.serverFailureMessage()
        }
        _contact.value = RemoteState.Ready(null)
        return null
    }

    private val _visits = MutableStateFlow<RemoteState<List<Visit>>>(RemoteState.Loading)

    /** Every visit request, newest first; null without a server, where a purifier carries its local ticket. */
    val visits: StateFlow<RemoteState<List<Visit>>>? = if (server == null) null else _visits.asStateFlow()

    suspend fun loadVisits() {
        if (server == null) return
        if (_visits.value is RemoteState.Failed) _visits.value = RemoteState.Loading
        _visits.value = _visits.value.reread(server::visits)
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
        _visits.value.valueOrNull?.let { _visits.value = RemoteState.Ready(listOf(visit) + it) }
        return VisitRequestResult.Sent
    }

    /** Returns a message when the visit was not cancelled. */
    suspend fun cancelVisit(id: String): String? {
        val visit = try {
            checkNotNull(server).cancelVisit(id)
        } catch (e: ApiException) {
            if ((e as? ApiException.Status)?.reason != VISIT_COMPLETED) return e.serverFailureMessage()
            loadVisits()
            return "이미 끝난 방문이라 취소할 수 없어요."
        }
        _visits.value.valueOrNull?.let { visits ->
            _visits.value = RemoteState.Ready(visits.map { if (it.id == id) visit else it })
        }
        return null
    }
}
