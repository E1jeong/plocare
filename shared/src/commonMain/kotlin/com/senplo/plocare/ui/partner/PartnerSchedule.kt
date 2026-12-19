package com.senplo.plocare.ui.partner

import com.senplo.plocare.ui.consumer.dashboard.formatKoreanMonthDay
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanWeekday
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.plus

// ---- Days off (draft 524:1897) ----

internal fun firstOfMonth(date: LocalDate): LocalDate = LocalDate(date.year, date.month, 1)

internal fun addMonths(firstOfMonth: LocalDate, months: Int): LocalDate = firstOfMonth.plus(months, DateTimeUnit.MONTH)

/** `2026년 12월` */
internal fun monthTitle(date: LocalDate): String = "${date.year}년 ${date.month.ordinal + 1}월"

/** Weeks of the month, Sunday first; cells outside the month are null. */
internal fun calendarWeeks(firstOfMonth: LocalDate): List<List<LocalDate?>> {
    val leading = List<LocalDate?>(firstOfMonth.dayOfWeek.isoDayNumber % 7) { null }
    val days = List(firstOfMonth.daysUntil(addMonths(firstOfMonth, 1))) { firstOfMonth.plus(it, DateTimeUnit.DAY) }
    return (leading + days).chunked(7).map { week -> week + List(7 - week.size) { null } }
}

/** `고른 날 3일 • 12월 13일(일), 20일(일), 24일(목)`: the month is written once per month. */
internal fun dayOffSummary(days: Collection<LocalDate>): String {
    if (days.isEmpty()) return "고른 날이 없어요"
    val sorted = days.sorted()
    val labels = sorted.mapIndexed { index, day ->
        val previous = sorted.getOrNull(index - 1)
        if (previous != null && firstOfMonth(previous) == firstOfMonth(day)) {
            "${day.day}일(${formatKoreanWeekday(day)})"
        } else {
            "${formatKoreanMonthDay(day)}(${formatKoreanWeekday(day)})"
        }
    }
    return "고른 날 ${days.size}일 • ${labels.joinToString(", ")}"
}

// ---- Arrival time (draft 542:2486) ----

/** Six half-hour choices inside the customer's preferred half day. */
internal fun arrivalTimeChoices(preferredPeriod: String): List<LocalTime> {
    val firstMinute = if (preferredPeriod == "오후") 13 * 60 + 30 else 9 * 60
    return List(6) { LocalTime.fromSecondOfDay((firstMinute + it * 30) * 60) }
}

/** Chip text `9:30`. */
internal fun arrivalChipLabel(time: LocalTime): String = "${time.hour}:${time.minute.toString().padStart(2, '0')}"

/** Visit time text `09:30`. */
internal fun arrivalClock(time: LocalTime): String = arrivalChipLabel(time).padStart(5, '0')

/** `오전 10:30` */
internal fun arrivalTimeLabel(time: LocalTime): String {
    val hour = (time.hour + 11) % 12 + 1
    return "${if (time.hour < 12) "오전" else "오후"} $hour:${time.minute.toString().padStart(2, '0')}"
}

/** Typed `930` or `1430` as a time; null while incomplete or out of range. */
internal fun parseArrivalTime(digits: String): LocalTime? {
    if (digits.length !in 3..4 || digits.any { !it.isDigit() }) return null
    val hour = digits.dropLast(2).toInt()
    val minute = digits.takeLast(2).toInt()
    return if (hour in 0..23 && minute in 0..59) LocalTime(hour, minute) else null
}

/** `정*아 • 고객 희망 오전 • 이동 약 12분` */
internal fun arrivalSheetSubtitle(visit: PartnerVisitFixture): String =
    "${visit.maskedName} • 고객 희망 ${visit.preferredPeriod} • 이동 약 ${visit.travelMinutes}분"

// ---- Another date (draft 542:2455) ----

internal const val PROPOSAL_MESSAGE_MAX_LENGTH = 100

internal data class VisitProposal(
    val date: LocalDate,
    /** `오전` or `오후`. */
    val period: String,
    val message: String = "",
)

/** The six working days after the customer's last preferred date. */
internal fun proposalDates(request: PartnerVisitRequest, daysOff: Collection<LocalDate>): List<LocalDate> {
    val last = request.options.maxOf { it.date }
    return generateSequence(last.plus(1, DateTimeUnit.DAY)) { it.plus(1, DateTimeUnit.DAY) }
        .filter { it !in daysOff }
        .take(6)
        .toList()
}

/** `11/10(월)` */
internal fun shortDateLabel(date: LocalDate): String =
    "${date.month.ordinal + 1}/${date.day}(${formatKoreanWeekday(date)})"

/** `12/30(수) 오전 제안` */
internal fun proposalLabel(proposal: VisitProposal): String = "${shortDateLabel(proposal.date)} ${proposal.period} 제안"

// ---- Directions ----

/**
 * Kakao Map directions link. It opens the Kakao Map app where installed and the browser elsewhere. The label is
 * fixed, so no customer detail besides the position leaves the app.
 */
internal fun directionsUrl(visit: PartnerVisitFixture): String =
    "https://map.kakao.com/link/to/%EB%B0%A9%EB%AC%B8%EC%A7%80,${visit.latitude},${visit.longitude}"
