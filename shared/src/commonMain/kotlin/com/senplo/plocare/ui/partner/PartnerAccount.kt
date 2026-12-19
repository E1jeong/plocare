package com.senplo.plocare.ui.partner

import com.senplo.plocare.ui.consumer.dashboard.formatIntWithComma
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

internal const val PARTNER_NAME_MAX_LENGTH = 20

// Sample center and account until partner accounts exist (NV-07).
internal const val PARTNER_SAMPLE_CENTER = "OO센터"
internal const val PARTNER_SAMPLE_REGIONS = "성동구 / 광진구"
internal const val PARTNER_SAMPLE_ACCOUNT = "kim****@partner.plocare"

internal data class PartnerProfile(
    val name: String = "김파트너",
    val phoneDigits: String = "01098765432",
) {
    val initial: String get() = name.take(1)
    val title: String get() = "$name 기사님"
}

/** Sample figures of the current month, shown on 마이페이지 and 작업 • 정산 내역 (542:2258). */
internal data class PartnerMonthFigures(
    val visits: Int,
    val filters: Int,
    val delayed: Int,
    val expectedKrw: Int,
)

internal val samplePartnerMonth = PartnerMonthFigures(visits = 18, filters = 41, delayed = 1, expectedKrw = 1_230_000)

internal data class SettlementEntry(
    val date: LocalDate,
    val customer: String,
    val detail: String,
    val amountKrw: Int,
    /** A cancelled visit is listed but not paid. */
    val excluded: Boolean = false,
)

/** Draft 542:2299 rows, dated three and four days back. */
internal fun sampleSettlement(today: LocalDate): List<SettlementEntry> {
    val later = today.minus(3, DateTimeUnit.DAY)
    val earlier = today.minus(4, DateTimeUnit.DAY)
    return listOf(
        SettlementEntry(later, "정*아 • 성동구 뚝섬로 27", "필터 3개 교체 • 오전 10:30", 81_000),
        SettlementEntry(later, "이*호 • 광진구 자양로 11", "필터 2개 교체 • 오후 2:00", 54_000),
        SettlementEntry(earlier, "박*민 • 성동구 왕십리로 50", "필터 4개 교체 • 오전 9:30", 108_000),
        SettlementEntry(earlier, "최*영 • 광진구 능동로 120", "고객 부재 • 방문 취소", 0, excluded = true),
    )
}

internal fun formatWon(amount: Int): String = "${formatIntWithComma(amount)}원"

/** Sample payday: the 10th of the next month. */
internal fun settlementPayday(month: LocalDate): String {
    val next = addMonths(firstOfMonth(month), 1)
    return "${monthTitle(next)} 10일"
}

internal data class CenterNotice(val title: String, val caption: String, val mustRead: Boolean = false)

/** Draft 542:2342 rows. */
internal val sampleCenterNotices = listOf(
    CenterNotice("12월 정산 일정 안내", "12.15 • OO센터", mustRead = true),
    CenterNotice("동절기 동파 주의 • 고객 안내 문구", "12.10 • 플로케어 본사", mustRead = true),
    CenterNotice("신규 정수기 모델 교육 일정", "12.02 • OO센터"),
    CenterNotice("안심번호 만료 정책 변경", "11.20 • 플로케어 본사"),
)
