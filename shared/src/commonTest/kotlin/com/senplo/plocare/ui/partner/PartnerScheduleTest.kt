package com.senplo.plocare.ui.partner

import androidx.lifecycle.SavedStateHandle
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class PartnerScheduleTest {
    private val today = LocalDate(2026, 12, 11)

    private fun session() = PartnerSession(
        SavedStateHandle(),
        TimeZone.of("Asia/Seoul"),
        Instant.parse("2026-12-11T03:00:00Z"),
    )

    @Test
    fun calendarStartsOnSundayAndFillsWholeWeeks() {
        val weeks = calendarWeeks(LocalDate(2026, 12, 1))
        assertTrue(weeks.all { it.size == 7 })
        assertEquals(listOf(null, null, 1, 2, 3, 4, 5), weeks.first().map { it?.day })
        assertEquals(listOf(27, 28, 29, 30, 31, null, null), weeks.last().map { it?.day })
        // A month that starts on Sunday has no leading gap.
        assertEquals(1, calendarWeeks(LocalDate(2026, 11, 1)).first().first()?.day)
    }

    @Test
    fun dayOffSummaryWritesTheMonthOncePerMonth() {
        val december = listOf(LocalDate(2026, 12, 24), LocalDate(2026, 12, 13), LocalDate(2026, 12, 20))
        assertEquals("고른 날 3일 • 12월 13일(일), 20일(일), 24일(목)", dayOffSummary(december))
        assertEquals(
            "고른 날 2일 • 12월 24일(목), 1월 3일(일)",
            dayOffSummary(listOf(LocalDate(2027, 1, 3), LocalDate(2026, 12, 24))),
        )
        assertEquals("고른 날이 없어요", dayOffSummary(emptyList()))
    }

    @Test
    fun arrivalTimesFollowThePreferredHalfDay() {
        assertEquals(
            listOf("9:00", "9:30", "10:00", "10:30", "11:00", "11:30"),
            arrivalTimeChoices("오전").map(::arrivalChipLabel),
        )
        assertTrue(arrivalTimeChoices("오후").all { it.hour >= 12 })
        assertEquals("오전 10:30", arrivalTimeLabel(LocalTime(10, 30)))
        assertEquals("오후 12:05", arrivalTimeLabel(LocalTime(12, 5)))
        assertEquals("오전 12:00", arrivalTimeLabel(LocalTime(0, 0)))
        assertEquals("오후 2:00", arrivalTimeLabel(LocalTime(14, 0)))
    }

    @Test
    fun typedArrivalTimeMustBeComplete() {
        assertEquals(LocalTime(9, 30), parseArrivalTime("930"))
        assertEquals(LocalTime(14, 5), parseArrivalTime("1405"))
        assertNull(parseArrivalTime("14"))
        assertNull(parseArrivalTime("2400"))
        assertNull(parseArrivalTime("1260"))
    }

    @Test
    fun confirmedArrivalChangesOnlyThatOpenVisit() {
        val session = session()
        session.confirmArrival("C-1024", LocalTime(9, 30))
        val visit = session.visit("C-1024")!!
        assertEquals("09:30", visit.time)
        assertEquals("약 12분 • 오전 9:30 도착 예정", arrivalGuide(visit))
        // A completed visit keeps its time.
        session.confirmArrival("C-4096", LocalTime(11, 0))
        assertEquals("09:00", session.visit("C-4096")?.time)
        assertFalse(session.visit("C-2048")!!.arrivalConfirmed)
    }

    @Test
    fun proposalsComeAfterTheCustomersDatesAndSkipDaysOff() {
        val session = session()
        val request = session.requests.value.single()
        // The customer's last date is December 21.
        val dates = proposalDates(request, listOf(LocalDate(2026, 12, 24)))
        assertEquals(listOf(22, 23, 25, 26, 27, 28), dates.map { it.day })

        session.proposeDate(request.id, VisitProposal(dates.first(), "오전"))
        val waiting = session.requests.value.single()
        assertEquals("12/22(화) 오전 제안", waiting.proposal?.let(::proposalLabel))
        assertTrue(session.confirmRequest(request.id, 1))
    }

    @Test
    fun savedDaysOffReplaceTheOldOnes() {
        val session = session()
        assertEquals(sampleDaysOff(today), session.daysOff.value)
        session.saveDaysOff(listOf(LocalDate(2026, 12, 24), LocalDate(2026, 12, 13)))
        assertEquals(listOf(LocalDate(2026, 12, 13), LocalDate(2026, 12, 24)), session.daysOff.value)
    }

    @Test
    fun stockLogShowsThirtyDaysNewestFirst() {
        fun entry(month: Int, day: Int, hour: Int) = StockLogEntry(LocalDateTime(2026, month, day, hour, 5), "$hour", "기사 입력")
        val days = stockLogDays(listOf(entry(12, 10, 9), entry(12, 11, 8), entry(12, 10, 17), entry(11, 12, 9), entry(11, 11, 9)), today)
        assertEquals(listOf("12월 11일 (금)", "12월 10일 (목)", "11월 12일 (목)"), days.map { logDateLabel(it.first) })
        assertEquals(listOf("17:05", "09:05"), days[1].second.map { stockLogClock(it.at) })
    }

    @Test
    fun paydayIsInTheNextMonth() {
        assertEquals("2027년 1월 10일", settlementPayday(today))
        assertEquals("1,230,000원", formatWon(samplePartnerMonth.expectedKrw))
    }

    @Test
    fun directionsLinkCarriesNoCustomerDetail() {
        val visit = partnerVisits.first { it.customerId == "C-1024" }
        val url = directionsUrl(visit)
        assertTrue(url.endsWith(",37.5446,127.0557"))
        assertFalse(url.contains(visit.customerId))
    }
}
