package com.senplo.plocare.ui.consumer.filtercare

import com.senplo.plocare.ui.consumer.mypage.ContactAddressDraft
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

class VisitRequestFormTest {
    private val thursday = LocalDate(2026, 9, 10)

    @Test
    fun calendarStartsOnMondayOfThisWeekForThreeWeeks() {
        val days = visitCalendarDays(thursday)
        assertEquals(21, days.size)
        assertEquals(LocalDate(2026, 9, 7), days.first())
        assertEquals(DayOfWeek.MONDAY, days.first().dayOfWeek)
        assertEquals(LocalDate(2026, 9, 27), days.last())
    }

    @Test
    fun calendarNamesItsMonths() {
        assertEquals("2026년 9월", visitCalendarTitle(visitCalendarDays(thursday)))
        assertEquals("2026년 9월 ~ 10월", visitCalendarTitle(visitCalendarDays(LocalDate(2026, 9, 21))))
        assertEquals("2026년 12월 ~ 2027년 1월", visitCalendarTitle(visitCalendarDays(LocalDate(2026, 12, 19))))
        assertEquals("1/1", visitDayText(LocalDate(2027, 1, 1)))
        assertEquals("31", visitDayText(LocalDate(2026, 12, 31)))
    }

    @Test
    fun everyDayFromTomorrowIsSelectable() {
        assertFalse(isVisitDateSelectable(LocalDate(2026, 9, 9), thursday))
        assertFalse(isVisitDateSelectable(thursday, thursday))
        assertTrue(isVisitDateSelectable(LocalDate(2026, 9, 11), thursday))
        assertTrue(isVisitDateSelectable(LocalDate(2026, 9, 12), thursday))
    }

    @Test
    fun preferencesKeepPriorityOrderAndCapAtThree() {
        val a = LocalDate(2026, 9, 14)
        val b = LocalDate(2026, 9, 16)
        val c = LocalDate(2026, 9, 18)
        val d = LocalDate(2026, 9, 21)
        var dates = listOf<VisitPreference>()
        dates = toggleVisitDate(dates, b)
        dates = toggleVisitDate(dates, a)
        dates = toggleVisitDate(dates, c)
        assertEquals(listOf(b, a, c), dates.map { it.date })
        assertEquals(dates, toggleVisitDate(dates, d))
        assertEquals(listOf(b, c), toggleVisitDate(dates, a).map { it.date })
    }

    @Test
    fun preferenceLabelShowsMonthDayAndWeekday() {
        assertEquals("9월 14일(월)", visitPreferenceLabel(LocalDate(2026, 9, 14)))
    }

    @Test
    fun filterIdCodecRoundTrips() {
        assertEquals("kitchen-1,kitchen-2", encodeVisitFilterIds(listOf("kitchen-1", "kitchen-2")))
        assertEquals(listOf("kitchen-1", "kitchen-2"), decodeVisitFilterIds("kitchen-1,kitchen-2"))
        assertEquals(emptyList(), decodeVisitFilterIds(""))
    }

    @Test
    fun visitUsesTheRegisteredContactWithAMaskedNumber() {
        val saved = ContactAddressDraft(phoneDigits = "01011112222", address = "서울 중구 세종대로 110", addressDetail = "2층")
        assertEquals(VisitContact("서울 중구 세종대로 110", "2층", "010-****-2222"), visitContact(saved))
        assertEquals(DEFAULT_VISIT_CONTACT_MASKED, visitContact(null).phoneMasked)
    }
}
