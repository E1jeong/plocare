package com.senplo.plocare.ui.consumer.mypage

import com.senplo.plocare.domain.filter.FilterReplacementRecord
import com.senplo.plocare.domain.filter.VisitTicket
import com.senplo.plocare.ui.consumer.dashboard.formatIntWithComma
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanMonthDay
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanWeekday
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlin.math.round
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/** `2026.12.09`: the full history spans years, unlike the report's `12.09`. */
internal fun historyDateLabel(date: LocalDate): String =
    "${date.year}.${(date.month.ordinal + 1).toString().padStart(2, '0')}.${date.day.toString().padStart(2, '0')}"

/** Null without any measured water, e.g. before a sensor is registered. */
internal fun historyTotalLabel(record: FilterReplacementRecord): String? =
    round(record.cumulativeL).toInt().takeIf { it > 0 }?.let { "누적 ${formatIntWithComma(it)}L 사용 시점" }

/** `12월 20일 13:05까지 취소할 수 있어요`. */
internal fun undoDeadlineLabel(until: Instant, timeZone: TimeZone): String {
    val time = until.toLocalDateTime(timeZone)
    val clock = "${time.hour.toString().padStart(2, '0')}:${time.minute.toString().padStart(2, '0')}"
    return "${formatKoreanMonthDay(time.date)} ${clock}까지 취소할 수 있어요"
}

/** `9월 28일(월) 14~16시`; a ticket without a window shows only its start. */
internal fun visitTicketLabel(ticket: VisitTicket): String {
    val date = "${formatKoreanMonthDay(ticket.scheduledDate)}(${formatKoreanWeekday(ticket.scheduledDate)})"
    val end = ticket.windowEndHour
    return if (end == null) "$date ${ticket.hour}시" else "$date ${ticket.hour}~${end}시"
}
