package com.senplo.plocare.notification

import com.russhwolf.settings.MapSettings
import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.auth.SessionStore
import com.senplo.plocare.domain.filter.DashboardFixtures
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.days
import kotlin.time.Instant

class ReplacementRemindersTest {
    private val seoul = TimeZone.of("Asia/Seoul")
    private val start = Instant.parse("2026-11-20T03:00:00Z")
    private val kitchen = DashboardFixtures.devices(start, seoul).first { it.id == DashboardFixtures.KITCHEN_ID }

    private class FakeScheduler : ReminderScheduler {
        var running = false

        override fun start() {
            running = true
        }

        override fun stop() {
            running = false
        }
    }

    private val settings = MapSettings()
    private val scheduler = FakeScheduler()
    private var now = start
    private val reminders = ReplacementReminders(settings, scheduler, seoul) { now }

    @Test
    fun aFilterIsAnnouncedAWeekBeforeAndOnItsDay() {
        // The first filter of the sample is due in 12 days, the second in 20.
        val first = plannedReplacements(listOf(kitchen), start, seoul).minBy { it.date }
        assertEquals(LocalDate(2026, 12, 2), first.date)
        reminders.setEnabled(true, listOf(kitchen))
        assertTrue(scheduler.running)
        assertEquals(emptyList(), reminders.due())

        now = start + 5.days
        val soon = reminders.due().single()
        assertEquals("${kitchen.nickname} 필터 교체가 가까워요", soon.title)
        assertEquals("${first.stage}단 ${first.filterName} • 12월 2일(수) 교체 예상", soon.text)
        reminders.markSent()
        assertEquals(emptyList(), reminders.due())

        now = start + 12.days
        assertEquals("${kitchen.nickname} 필터를 교체할 때가 됐어요", reminders.due().single().title)
        assertTrue("오늘 교체 예정" in reminders.due().single().text)
        reminders.markSent()
        assertEquals(emptyList(), reminders.due())
    }

    @Test
    fun aFilterWithoutAReplacementDayIsNeverAnnounced() {
        val unknown = kitchen.copy(filters = kitchen.filters.map { it.copy(ratedCapacityL = 0.0, cycleMonths = null, cycleExpiryDate = null) })
        reminders.setEnabled(true, listOf(unknown))
        now = start + 3_000.days
        assertEquals(emptyList(), reminders.due())
    }

    @Test
    fun aReplacedFilterIsNotAnnouncedAnymore() {
        reminders.setEnabled(true, listOf(kitchen))
        now = start + 5.days
        assertEquals(1, reminders.due().size)
        reminders.update(listOf(kitchen.copy(filters = kitchen.filters.drop(1))))
        assertEquals(emptyList(), reminders.due())
    }

    @Test
    fun turnedOffNothingIsKept() {
        reminders.update(listOf(kitchen))
        assertFalse(scheduler.running)
        reminders.setEnabled(true, listOf(kitchen))
        reminders.setEnabled(false, listOf(kitchen))
        now = start + 30.days
        assertFalse(scheduler.running)
        assertEquals(emptyList(), reminders.due())
        assertEquals(setOf("plocare.reminders.enabled"), settings.keys)
    }

    @Test
    fun signingOutForgetsThePurifiersAndKeepsTheSetting() {
        val sessions = SessionStore(settings, onCleared = reminders::clear) { start.epochSeconds }
        sessions.save(AppSession("token", expiresAt = start.epochSeconds + 100))
        reminders.setEnabled(true, listOf(kitchen))
        sessions.clear()
        assertFalse(scheduler.running)
        assertEquals(setOf("plocare.reminders.enabled"), settings.keys)
        // The next refresh after a sign-in starts the check again.
        ReplacementReminders(settings, scheduler, seoul) { now }.update(listOf(kitchen))
        assertTrue(scheduler.running)
    }
}
