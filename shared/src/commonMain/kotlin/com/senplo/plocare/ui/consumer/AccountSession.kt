package com.senplo.plocare.ui.consumer

import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.serverFailureMessage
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
}
