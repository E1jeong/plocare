package com.senplo.plocare.ui.consumer.filtercare

import androidx.compose.runtime.saveable.listSaver
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanMonthDay
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanWeekday
import com.senplo.plocare.ui.consumer.mypage.ContactAddressDraft
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.isoDayNumber
import kotlinx.datetime.minus
import kotlinx.datetime.number
import kotlinx.datetime.plus

// Sample contact of the demo until the user saves one on the contact/address screen (Figma 11).
internal const val DEFAULT_VISIT_ADDRESS = "서울 성동구 성수일로 10"
internal const val DEFAULT_VISIT_ADDRESS_DETAIL = "OO아파트 101동 1203호"
internal const val DEFAULT_VISIT_CONTACT_MASKED = "010-****-1234"

internal data class VisitContact(val address: String, val addressDetail: String, val phoneMasked: String)

internal fun visitContact(saved: ContactAddressDraft?): VisitContact = if (saved == null) {
    VisitContact(DEFAULT_VISIT_ADDRESS, DEFAULT_VISIT_ADDRESS_DETAIL, DEFAULT_VISIT_CONTACT_MASKED)
} else {
    VisitContact(saved.address, saved.addressDetail, "${saved.phoneDigits.take(3)}-****-${saved.phoneDigits.takeLast(4)}")
}

/** Visit preferences take only AM/PM; the exact arrival time is agreed by phone. */
internal enum class VisitTimeWindow(val label: String, val startHour: Int, val endHour: Int) {
    MORNING("오전", 10, 12),
    AFTERNOON("오후", 14, 16),
}

internal const val MAX_VISIT_PREFERENCES = 3
private const val VISIT_CALENDAR_WEEKS = 3

internal data class VisitPreference(
    val date: LocalDate,
    val window: VisitTimeWindow,
)

internal data class VisitRequestDraft(
    val contact: String,
    val address: String,
    val selectedFilterIds: Set<String>,
    /** In priority order; the first one seeds the local visit ticket. */
    val preferences: List<VisitPreference>,
)

internal fun encodeVisitFilterIds(ids: List<String>): String = ids.joinToString(",")

internal fun decodeVisitFilterIds(raw: String): List<String> =
    raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }

/** Figma 08 calendar: Monday-first weeks starting with the current week. */
internal fun visitCalendarDays(today: LocalDate, weeks: Int = VISIT_CALENDAR_WEEKS): List<LocalDate> {
    val monday = today.minus(today.dayOfWeek.isoDayNumber - 1, DateTimeUnit.DAY)
    return List(weeks * 7) { monday.plus(it, DateTimeUnit.DAY) }
}

/** `2026년 9월`, `2026년 9월 ~ 10월`, or `2026년 12월 ~ 2027년 1월`. */
internal fun visitCalendarTitle(days: List<LocalDate>): String {
    val first = days.first()
    val last = days.last()
    val start = "${first.year}년 ${first.month.number}월"
    return when {
        first.year != last.year -> "$start ~ ${last.year}년 ${last.month.number}월"
        first.month != last.month -> "$start ~ ${last.month.number}월"
        else -> start
    }
}

/** The first day of a month names its month: `1/1`. */
internal fun visitDayText(date: LocalDate): String = if (date.day == 1) "${date.month.number}/1" else date.day.toString()

/** The server takes any day from tomorrow; the center agrees the real date by phone. */
internal fun isVisitDateSelectable(date: LocalDate, today: LocalDate): Boolean = date > today

/** A new date starts with the morning; a fourth date changes nothing. */
internal fun toggleVisitDate(
    current: List<VisitPreference>,
    date: LocalDate,
    max: Int = MAX_VISIT_PREFERENCES,
): List<VisitPreference> = when {
    current.any { it.date == date } -> current.filterNot { it.date == date }
    current.size >= max -> current
    else -> current + VisitPreference(date, VisitTimeWindow.MORNING)
}

internal fun visitPreferenceLabel(date: LocalDate): String =
    "${formatKoreanMonthDay(date)}(${formatKoreanWeekday(date)})"

/** Keeps the chosen dates while the contact screen is open. */
internal val VisitPreferencesSaver = listSaver<List<VisitPreference>, String>(
    save = { list -> list.map { "${it.date}/${it.window.name}" } },
    restore = { list ->
        list.map { VisitPreference(LocalDate.parse(it.substringBefore('/')), VisitTimeWindow.valueOf(it.substringAfter('/'))) }
    },
)
