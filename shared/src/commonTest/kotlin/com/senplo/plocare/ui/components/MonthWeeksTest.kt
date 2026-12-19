package com.senplo.plocare.ui.components

import com.senplo.plocare.ui.consumer.filtercare.replacementDayLabel
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class MonthWeeksTest {
    @Test
    fun monthStartsOnItsWeekdayAndEndsWithItsLastDay() {
        // 1 December 2026 is a Tuesday.
        val weeks = monthWeeks(LocalDate(2026, 12, 1))
        assertEquals(listOf(null, 1, 2, 3, 4, 5, 6), weeks.first().map { it?.day })
        assertEquals(listOf(28, 29, 30, 31, null, null, null), weeks.last().map { it?.day })
        // February 2027 fills exactly four weeks.
        assertEquals(4, monthWeeks(LocalDate(2027, 2, 1)).size)
    }

    @Test
    fun replacementDayNamesTodayAndTheYearOfAnOlderDay() {
        val today = LocalDate(2027, 1, 2)
        assertEquals("오늘 (1월 2일)", replacementDayLabel(today, today))
        assertEquals("1월 1일", replacementDayLabel(LocalDate(2027, 1, 1), today))
        assertEquals("2026년 12월 30일", replacementDayLabel(LocalDate(2026, 12, 30), today))
    }
}
