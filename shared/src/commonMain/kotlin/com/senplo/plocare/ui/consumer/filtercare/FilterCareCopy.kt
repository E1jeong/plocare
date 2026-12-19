package com.senplo.plocare.ui.consumer.filtercare

import com.senplo.plocare.domain.filter.FilterSnapshot
import com.senplo.plocare.domain.filter.ReplacementReason
import com.senplo.plocare.ui.consumer.dashboard.NO_SCHEDULE_LABEL
import com.senplo.plocare.ui.consumer.dashboard.filterTitle
import com.senplo.plocare.ui.consumer.dashboard.formatIntWithComma
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanMonthDay
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanWeekday
import com.senplo.plocare.ui.consumer.dashboard.usagePercentLabel
import kotlinx.datetime.LocalDate
import kotlin.math.round

internal fun dDayBadge(remainingDays: Int): String = when {
    remainingDays > 0 -> "D-$remainingDays"
    remainingDays == 0 -> "D-day"
    else -> "D+${-remainingDays}"
}

/** `D-12`, or [NO_SCHEDULE_LABEL] when the date is unknown. */
internal fun replacementBadge(filter: FilterSnapshot): String =
    if (filter.hasSchedule) dDayBadge(filter.effectiveRemainingDays) else NO_SCHEDULE_LABEL

/** `98% 사용 • D-12` under a filter the user can choose. */
internal fun filterChoiceUsage(filter: FilterSnapshot): String =
    "${usagePercentLabel(filter)} 사용 • ${replacementBadge(filter)}"

/** The confirmation names every filter that the record will contain. */
internal fun replacementTargets(filters: List<FilterSnapshot>): String =
    filters.sortedBy { it.stage }.joinToString("\n") { filterTitle(it) }

/** Figma 74:721: `11월 10일(화) 도달 예상` this year, `2027년 4월 8일 교환주기 만료` in another year. */
internal fun filterStatusDateLabel(filter: FilterSnapshot, today: LocalDate): String {
    if (!filter.hasSchedule) return "교체할 날짜를 계산할 수 없어요"
    val date = filter.effectiveDate
    val dateLabel = if (date.year == today.year) {
        "${formatKoreanMonthDay(date)}(${formatKoreanWeekday(date)})"
    } else {
        "${date.year}년 ${formatKoreanMonthDay(date)}"
    }
    val reason = when (filter.replacementReason) {
        ReplacementReason.CAPACITY -> "도달 예상"
        ReplacementReason.CYCLE_EXPIRY -> "교환주기 만료"
    }
    return "$dateLabel $reason"
}

/** `2,950 / 3,000L`; null for cycle-only filters without rated liters (`CAT-01`). */
internal fun usageOverRatedSpaced(filter: FilterSnapshot): String? =
    if (filter.ratedCapacityL > 0.0) {
        "${formatIntWithComma(round(filter.usageL).toInt())} / ${formatIntWithComma(round(filter.ratedCapacityL).toInt())}L"
    } else {
        null
    }

/** Nearest replacement first; filters without a schedule come last. */
internal fun sortedByReplacement(filters: List<FilterSnapshot>): List<FilterSnapshot> =
    filters.sortedWith(compareBy({ !it.hasSchedule }, { it.effectiveRemainingDays }, { it.stage }))

internal fun usageFraction(filter: FilterSnapshot): Float =
    (filter.exhaustionPercent / 100.0).toFloat().coerceIn(0f, 1f)

internal fun wonFrom(amountKrw: Int): String = "${formatIntWithComma(amountKrw)}원~"

/** `오늘 (12월 19일)`, or only the date of an earlier day. */
internal fun replacementDayLabel(day: LocalDate, today: LocalDate): String {
    val date = formatKoreanMonthDay(day)
    return when {
        day == today -> "오늘 ($date)"
        day.year != today.year -> "${day.year}년 $date"
        else -> date
    }
}
