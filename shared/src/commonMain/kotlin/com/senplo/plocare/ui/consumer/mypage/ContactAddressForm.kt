package com.senplo.plocare.ui.consumer.mypage

import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

internal const val CONTACT_NOTE_MAX_LENGTH = 30
internal const val CONTACT_NAME_MAX_LENGTH = 50
internal const val CONTACT_ADDRESS_MAX_LENGTH = 200
internal const val CONTACT_ADDRESS_DETAIL_MAX_LENGTH = 100
private const val MOBILE_NUMBER_MAX_DIGITS = 11

/** Contact, address, and consents shared by Figma 11 (114:1721) and its first-use sheets (79:1713, 180:1079). */
internal data class ContactAddressDraft(
    val name: String = "",
    val phoneDigits: String = "",
    val address: String = "",
    val addressDetail: String = "",
    /** Five digits from the address search; blank for a typed address. */
    val postcode: String = "",
    val note: String = "",
    val privacyConsent: Boolean = false,
    val partnerConsent: Boolean = false,
) {
    val hasConsents: Boolean get() = privacyConsent && partnerConsent

    // Personal data; keep it out of logs.
    override fun toString(): String = "ContactAddressDraft"
}

internal val ContactAddressDraftSaver = listSaver<ContactAddressDraft, Any>(
    save = { listOf(it.name, it.phoneDigits, it.address, it.addressDetail, it.note, it.privacyConsent, it.partnerConsent, it.postcode) },
    restore = {
        ContactAddressDraft(
            name = it[0] as String,
            phoneDigits = it[1] as String,
            address = it[2] as String,
            addressDetail = it[3] as String,
            note = it[4] as String,
            privacyConsent = it[5] as Boolean,
            partnerConsent = it[6] as Boolean,
            postcode = it[7] as String,
        )
    },
)

internal enum class ContactConsent(val label: String) {
    PRIVACY("[필수] 개인정보 수집•이용 동의"),
    PARTNER_SHARING("[필수] 담당 기사• 센터 제공 (번호는 안심번호로)"),
}

internal fun sanitizePhoneDigits(raw: String): String =
    raw.filter { it.isDigit() }.take(MOBILE_NUMBER_MAX_DIGITS)

/** Progressive 3-4-4 grouping that matches the `010-0000-0000` placeholder. */
internal fun formatPhoneNumber(digits: String): String = buildString {
    digits.forEachIndexed { index, digit ->
        if (index == 3 || index == 7) append('-')
        append(digit)
    }
}

internal fun isValidMobileNumber(digits: String): Boolean =
    digits.length in 10..MOBILE_NUMBER_MAX_DIGITS && digits.startsWith("01")

internal fun limitContactNote(raw: String): String = raw.take(CONTACT_NOTE_MAX_LENGTH)

internal fun contactNoteCounter(note: String): String = "${note.length}/$CONTACT_NOTE_MAX_LENGTH"

/** A typed change makes the postcode of the searched address unreliable. */
internal fun ContactAddressDraft.withTypedAddress(text: String): ContactAddressDraft =
    copy(address = text.take(CONTACT_ADDRESS_MAX_LENGTH), postcode = "")

/** Sheet step 1 (79:1713) asks for the name; the full screen (114:1721) does not. */
internal fun ContactAddressDraft.hasContactBasics(requireName: Boolean): Boolean =
    (!requireName || name.isNotBlank()) && isValidMobileNumber(phoneDigits) && address.isNotBlank()

internal fun ContactAddressDraft.hasRequiredAgreement(signed: Boolean): Boolean =
    hasConsents && signed

internal fun ContactAddressDraft.consented(consent: ContactConsent): Boolean = when (consent) {
    ContactConsent.PRIVACY -> privacyConsent
    ContactConsent.PARTNER_SHARING -> partnerConsent
}

internal fun ContactAddressDraft.withConsent(consent: ContactConsent, agreed: Boolean): ContactAddressDraft =
    when (consent) {
        ContactConsent.PRIVACY -> copy(privacyConsent = agreed)
        ContactConsent.PARTNER_SHARING -> copy(partnerConsent = agreed)
    }

/** Shows stored digits with hyphens while keeping the cursor on the matching digit. */
internal object PhoneNumberTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val digits = text.text
        val formatted = formatPhoneNumber(digits)
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                offset + (if (offset > 3) 1 else 0) + (if (offset > 7) 1 else 0)

            override fun transformedToOriginal(offset: Int): Int =
                (offset - (if (offset > 3) 1 else 0) - (if (offset > 8) 1 else 0)).coerceIn(0, digits.length)
        }
        return TransformedText(AnnotatedString(formatted), mapping)
    }
}
