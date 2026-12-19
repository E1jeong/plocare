package com.senplo.plocare.ui.consumer.mypage

import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.domain.filter.PurifierDevice

/**
 * Figma 283:6603: `제조사 A • A-IN900 4개 필터 • 센서 연결됨`. The sensor part stays `센서 연결됨` like the
 * Dashboard badge until the not-connected design arrives (2026-11-20 user decision).
 */
internal fun purifierSummary(device: PurifierDevice): String {
    val model = listOf(device.makerName, device.modelCode)
        .filter { it.isNotBlank() }
        .joinToString(" • ")
    val filters = "${device.filters.size}개 필터"
    val head = if (model.isEmpty()) filters else "$model $filters"
    return "$head • 센서 연결됨"
}

/** Figma `김*정`: every character between the first and the last is masked. */
internal fun maskName(name: String): String {
    val trimmed = name.trim()
    return when (trimmed.length) {
        0, 1 -> trimmed
        2 -> "${trimmed.first()}*"
        else -> "${trimmed.first()}${"*".repeat(trimmed.length - 2)}${trimmed.last()}"
    }
}

/** Figma `kim****@gmail.com`: the first three characters of the local part stay. */
internal fun maskEmail(email: String): String {
    val at = email.indexOf('@')
    if (at <= 0) return "****"
    return "${email.take(minOf(3, at))}****${email.substring(at)}"
}

/** Without an account the card shows the Figma sample (Web demo). */
internal fun profileName(account: AppSession?): String = when {
    account == null -> "김*정 님"
    account.displayName.isNullOrBlank() -> "내 계정"
    else -> "${maskName(account.displayName)} 님"
}

internal fun profileInitial(account: AppSession?): String = when {
    account == null -> "김"
    account.displayName.isNullOrBlank() -> "나"
    else -> account.displayName.trim().take(1)
}

internal fun profileAccountLine(account: AppSession?): String = when {
    account == null -> "Google 계정 kim****@gmail.com"
    account.email.isNullOrBlank() -> "Google 계정"
    else -> "Google 계정 ${maskEmail(account.email)}"
}

internal const val PROFILE_NAME_MAX_LENGTH = 20

internal fun editableProfileName(account: AppSession?): String =
    if (account == null) "김민정" else account.displayName.orEmpty()

/** Null when no phone number is registered; without an account the Figma sample shows. */
internal fun profilePhone(account: AppSession?, contact: ContactAddressDraft?): String? = when {
    contact != null -> formatPhoneNumber(contact.phoneDigits)
    account == null -> "010-1234-5678"
    else -> null
}

internal fun profileAddress(account: AppSession?, contact: ContactAddressDraft?): String? = when {
    contact != null -> "${contact.address} ${contact.addressDetail}".trim()
    account == null -> "서울 성동구 성수일로 10 OO아파트 101동 1203호"
    else -> null
}
