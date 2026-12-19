package com.senplo.plocare.ui.consumer

import com.senplo.plocare.domain.filter.ReplacedFilter
import com.senplo.plocare.network.ApiInquiryStatus
import com.senplo.plocare.network.ContactConsentInput
import com.senplo.plocare.network.ContactResponse
import com.senplo.plocare.network.InquiryResponse
import com.senplo.plocare.network.UpdateContactRequest
import com.senplo.plocare.network.VisitResponse
import com.senplo.plocare.network.toDomain
import com.senplo.plocare.ui.consumer.filtercare.Visit
import com.senplo.plocare.ui.consumer.filtercare.VisitPreference
import com.senplo.plocare.ui.consumer.filtercare.VisitStatus
import com.senplo.plocare.ui.consumer.filtercare.VisitTimeWindow
import com.senplo.plocare.ui.consumer.mypage.ContactAddressDraft
import com.senplo.plocare.ui.consumer.support.Inquiry
import com.senplo.plocare.ui.consumer.support.InquiryCategory
import com.senplo.plocare.ui.consumer.support.TermsDocument
import kotlin.time.Instant

private val currentConsent = ContactConsentInput(
    privacyVersion = TermsDocument.PRIVACY_CONSENT.version,
    partnerSharingVersion = TermsDocument.PARTNER_CONSENT.version,
)

/** An agreement to an older document counts as none, so the form asks again. */
internal fun ContactResponse.toDraft(): ContactAddressDraft? {
    if (phone == null || roadAddress == null) return null
    return ContactAddressDraft(
        name = name.orEmpty(),
        phoneDigits = phone,
        address = roadAddress,
        addressDetail = addressDetail.orEmpty(),
        postcode = postcode.orEmpty(),
        note = note.orEmpty(),
        privacyConsent = consent?.privacyVersion == currentConsent.privacyVersion,
        partnerConsent = consent?.partnerSharingVersion == currentConsent.partnerSharingVersion,
    )
}

internal fun ContactAddressDraft.toRequest(withConsent: Boolean) = UpdateContactRequest(
    name = name.trim().ifEmpty { null },
    phone = phoneDigits.ifEmpty { null },
    roadAddress = address.trim().ifEmpty { null },
    addressDetail = addressDetail.trim().ifEmpty { null },
    postcode = postcode.ifEmpty { null },
    note = note.trim().ifEmpty { null },
    consent = currentConsent.takeIf { withConsent },
)

internal fun InquiryResponse.toInquiry() = Inquiry(
    id = id,
    category = InquiryCategory.valueOf(category.name),
    content = content,
    answer = answer.takeIf { status == ApiInquiryStatus.ANSWERED },
    sentAt = Instant.fromEpochSeconds(createdAt),
)

internal fun VisitResponse.toVisit() = Visit(
    id = id,
    status = VisitStatus.valueOf(status.name),
    purifierId = purifierId,
    purifierName = purifierNickname,
    filters = filters.map { ReplacedFilter(it.stage, it.name, it.filterType.toDomain()) },
    preferences = preferences.map { VisitPreference(it.date, VisitTimeWindow.valueOf(it.window.name)) },
    requestedAt = Instant.fromEpochSeconds(createdAt),
)
