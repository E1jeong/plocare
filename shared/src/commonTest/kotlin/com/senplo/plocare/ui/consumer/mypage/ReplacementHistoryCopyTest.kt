package com.senplo.plocare.ui.consumer.mypage

import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.VisitTicket
import com.senplo.plocare.domain.filter.replacedFilters
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Instant

class ReplacementHistoryCopyTest {
    @Test
    fun recordShowsItsYearTotalAndEveryFilter() {
        val device = DashboardFixtures.kitchenPurifier(LocalDate(2026, 9, 10), Instant.parse("2026-09-10T03:00:00Z"))
        val record = device.replacementHistory[1]
        assertEquals("2026.03.15", historyDateLabel(record.replacedOn))
        assertEquals("누적 3,120L 사용 시점", historyTotalLabel(record))
        assertEquals(listOf(1, 2), device.replacedFilters(record).map { it.stage })
    }

    @Test
    fun visitShowsItsWindowOnlyWhenItHasOne() {
        val ticket = VisitTicket(LocalDate(2026, 9, 28), 14, 0, null, listOf("a"))
        assertEquals("9월 28일(월) 14시", visitTicketLabel(ticket))
        assertEquals("9월 28일(월) 14~16시", visitTicketLabel(ticket.copy(windowEndHour = 16)))
    }
}
