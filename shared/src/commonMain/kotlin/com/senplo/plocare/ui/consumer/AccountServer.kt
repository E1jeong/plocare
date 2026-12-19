package com.senplo.plocare.ui.consumer

import com.senplo.plocare.network.ApiInquiryCategory
import com.senplo.plocare.network.ApiVisitPreference
import com.senplo.plocare.network.ApiVisitWindow
import com.senplo.plocare.network.CreateInquiryRequest
import com.senplo.plocare.network.CreateVisitRequest
import com.senplo.plocare.network.PloCareApi
import com.senplo.plocare.ui.consumer.filtercare.Visit
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestDraft
import com.senplo.plocare.ui.consumer.mypage.ContactAddressDraft
import com.senplo.plocare.ui.consumer.support.Inquiry
import com.senplo.plocare.ui.consumer.support.InquiryCategory

/** The signed-in user's own records on the server. */
class AccountServer(private val api: PloCareApi) {
    /** Null until the user saved a phone number and an address. */
    internal suspend fun contact(): ContactAddressDraft? = api.contact().toDraft()

    /** Sends every field, so an emptied one is cleared. [withConsent] records an agreement to the current documents. */
    internal suspend fun saveContact(draft: ContactAddressDraft, withConsent: Boolean): ContactAddressDraft? =
        api.updateContact(draft.toRequest(withConsent)).toDraft()

    internal suspend fun deleteContact() = api.deleteContact()

    internal suspend fun inquiries(): List<Inquiry> = api.inquiries().map { it.toInquiry() }

    internal suspend fun sendInquiry(category: InquiryCategory, content: String): Inquiry =
        api.createInquiry(CreateInquiryRequest(ApiInquiryCategory.valueOf(category.name), content)).toInquiry()

    internal suspend fun visits(): List<Visit> = api.visits().map { it.toVisit() }

    internal suspend fun requestVisit(purifierId: String, draft: VisitRequestDraft): Visit = api.createVisit(
        CreateVisitRequest(
            purifierId = purifierId,
            filterIds = draft.selectedFilterIds.toList(),
            preferences = draft.preferences.map { ApiVisitPreference(it.date, ApiVisitWindow.valueOf(it.window.name)) },
        ),
    ).toVisit()

    internal suspend fun cancelVisit(id: String): Visit = api.cancelVisit(id).toVisit()
}
