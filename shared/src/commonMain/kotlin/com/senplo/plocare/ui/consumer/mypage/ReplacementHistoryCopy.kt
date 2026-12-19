package com.senplo.plocare.ui.consumer.mypage

import com.senplo.plocare.domain.filter.FilterReplacementRecord
import com.senplo.plocare.domain.filter.VisitTicket
import com.senplo.plocare.ui.consumer.dashboard.formatIntWithComma
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanMonthDay
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanWeekday
import kotlinx.datetime.LocalDate
import kotlin.math.round

/** `2026.12.09`: the full history spans years, unlike the report's `12.09`. */
internal fun historyDateLabel(date: LocalDate): String =
    "${date.year}.${(date.month.ordinal + 1).toString().padStart(2, '0')}.${date.day.toString().padStart(2, '0')}"

internal fun historyTotalLabel(record: FilterReplacementRecord): String =
    "누적 ${formatIntWithComma(round(record.cumulativeL).toInt())}L 사용 시점"

/** `9월 28일(월) 14~16시`; a ticket without a window shows only its start. */
internal fun visitTicketLabel(ticket: VisitTicket): String {
    val date = "${formatKoreanMonthDay(ticket.scheduledDate)}(${formatKoreanWeekday(ticket.scheduledDate)})"
    val end = ticket.windowEndHour
    return if (end == null) "$date ${ticket.hour}시" else "$date ${ticket.hour}~${end}시"
}
