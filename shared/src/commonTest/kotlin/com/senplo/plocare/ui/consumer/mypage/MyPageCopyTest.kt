package com.senplo.plocare.ui.consumer.mypage

import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.domain.filter.DashboardFixtures
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class MyPageCopyTest {
    private val now = Instant.parse("2026-11-20T03:00:00Z")
    private val devices = DashboardFixtures.devices(now, TimeZone.of("Asia/Seoul"))

    @Test
    fun purifierSummaryJoinsModelAndFilterCount() {
        val kitchen = devices.first { it.id == DashboardFixtures.KITCHEN_ID }
        assertEquals(
            "제조사 A • A-IN900 ${kitchen.filters.size}개 필터 • 센서 연결됨",
            purifierSummary(kitchen),
        )
    }

    @Test
    fun purifierSummaryStaysConnectedForStaleTelemetry() {
        val stale = devices.first().copy(lastTelemetryAt = now - 48.hours)
        assertEquals(true, purifierSummary(stale).endsWith("• 센서 연결됨"))
        // An unfinished setup leaves a purifier without a sensor.
        assertEquals(true, purifierSummary(stale.copy(sensors = emptyList())).endsWith("• 센서 등록 전"))
    }

    @Test
    fun purifierSummarySkipsMissingMakerAndModel() {
        val device = devices.first().copy(makerName = "", modelCode = " ")
        assertEquals("${device.filters.size}개 필터 • 센서 연결됨", purifierSummary(device))
        val modelOnly = devices.first().copy(makerName = "", modelCode = "A-IN900")
        assertEquals("A-IN900 ${modelOnly.filters.size}개 필터 • 센서 연결됨", purifierSummary(modelOnly))
    }

    @Test
    fun profileMasksTheSignedInUser() {
        assertEquals("김*정", maskName("김수정"))
        assertEquals("이*", maskName("이든"))
        assertEquals("kim****@gmail.com", maskEmail("kimsujeong@gmail.com"))
        assertEquals("ab****@x.kr", maskEmail("ab@x.kr"))

        val account = AppSession("t", 1, displayName = "김수정", email = "kimsujeong@gmail.com")
        assertEquals("김*정 님", profileName(account))
        assertEquals("김", profileInitial(account))
        assertEquals("Google 계정 kim****@gmail.com", profileAccountLine(account))
        assertEquals("내 계정", profileName(AppSession("t", 1)))
        // The Web demo has no account and keeps the Figma sample.
        assertEquals("김*정 님", profileName(null))
    }

    @Test
    fun contactShowsTheRegisteredValuesAndTheSampleOnlyWithoutAnAccount() {
        val account = AppSession("t", 1)
        val contact = ContactAddressDraft(phoneDigits = "01011112222", address = "서울 중구 세종대로 110")
        assertEquals(null, profilePhone(account, null))
        assertEquals(null, profileAddress(account, null))
        assertEquals("010-1111-2222", profilePhone(account, contact))
        assertEquals("서울 중구 세종대로 110", profileAddress(account, contact))
        assertEquals("010-1234-5678", profilePhone(null, null))
    }
}
