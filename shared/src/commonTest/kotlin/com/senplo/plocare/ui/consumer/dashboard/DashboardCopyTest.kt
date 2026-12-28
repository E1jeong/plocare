package com.senplo.plocare.ui.consumer.dashboard

import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.FilterColorLevel
import com.senplo.plocare.domain.filter.FilterSnapshot
import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.domain.filter.buildDashboardSnapshot
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Instant

class DashboardCopyTest {
    private val timeZone = TimeZone.of("Asia/Seoul")
    private val today = LocalDate(2026, 9, 10) // Thursday
    private val now = Instant.parse("2026-09-10T03:00:00Z")

    @Test
    fun formatsUsageOverRatedAndPercent() {
        assertEquals("1,500", formatIntWithComma(1_500))
        val filter = sampleFilter(usageL = 2_950.4, rated = 3_000.0, percent = 98.3)
        assertEquals("1단 세디먼트", filterTitle(filter))
        assertEquals("2,950/3,000L", usageOverRated(filter, today))
        assertEquals("98%", usagePercentLabel(filter))
    }

    @Test
    fun cycleOnlyFilterShowsExpiryInsteadOfLiters() {
        val filter = sampleFilter(usageL = 0.0, rated = 0.0, percent = 40.0, days = 20)
        assertEquals("9월 30일 주기 만료", usageOverRated(filter, today))
        val nextYear = sampleFilter(usageL = 0.0, rated = 0.0, percent = 0.0, days = 365)
        assertEquals("2027년 9월 10일 만료", usageOverRated(nextYear, today))
    }

    @Test
    fun filterWithoutScheduleIsNotForecast() {
        val unknown = sampleFilter(usageL = 12.4, rated = 0.0, percent = 0.0, days = 0).copy(hasSchedule = false)
        assertEquals("주기 정보 없음", usageOverRated(unknown, today))
        assertEquals("12L", usagePercentLabel(unknown))
        assertNull(replacementBanner(snapshotWith(unknown)))
        assertNull(replacementForecast(snapshotWith(unknown)))

        val due = sampleFilter(id = "b", stage = 2, days = 10)
        assertEquals("b", replacementBanner(snapshotWith(unknown, due))?.filterId)
        assertNull(replacementForecast(snapshotWith(unknown, due))?.companionLine)
    }

    @Test
    fun gaugeFillsOneCellPerTenPercent() {
        assertEquals(0, gaugeFilledCells(0.0))
        assertEquals(0, gaugeFilledCells(-5.0))
        assertEquals(1, gaugeFilledCells(0.1))
        assertEquals(6, gaugeFilledCells(56.0))
        assertEquals(10, gaugeFilledCells(98.0))
        assertEquals(10, gaugeFilledCells(140.0))
        assertEquals(
            listOf(0.3f, 0.3f, 0.5f, 0.5f, 0.7f, 0.7f, 0.85f, 0.85f, 1f, 1f),
            (0 until GAUGE_CELL_COUNT).map(::gaugeCellAlpha),
        )
    }

    @Test
    fun bannerShowsNearestFilterWithinTwoWeeks() {
        val banner = assertNotNull(
            replacementBanner(snapshotWith(sampleFilter(days = 12, remainingL = 50.0), sampleFilter(id = "b", stage = 2, days = 40))),
        )
        assertEquals("a", banner.filterId)
        assertEquals("1단 세디먼트", banner.filterLabel)
        assertEquals("9월 22일(화) 교체 예상", banner.headline)
        assertEquals("남은 50L", banner.remainingLabel)
        assertEquals("9월 15일까지 새 필터를 준비해 주세요", banner.purchaseHint)
    }

    @Test
    fun bannerHiddenWhenEveryFilterIsFarOff() {
        assertNull(replacementBanner(snapshotWith(sampleFilter(days = 15), sampleFilter(id = "b", days = 40))))
    }

    @Test
    fun bannerHandlesOverdueAndLatePurchase() {
        val overdue = assertNotNull(replacementBanner(snapshotWith(sampleFilter(usageL = 1_545.0, remainingL = 0.0, days = 0))))
        assertEquals("교체 시기가 지났어요", overdue.headline)
        assertNull(overdue.remainingLabel)
        assertEquals("새 필터를 준비해 주세요", overdue.purchaseHint)

        val lastDay = assertNotNull(replacementBanner(snapshotWith(sampleFilter(days = PURCHASE_LEAD_DAYS))))
        assertEquals("새 필터를 준비해 주세요", lastDay.purchaseHint)

        val cycleOnly = assertNotNull(replacementBanner(snapshotWith(sampleFilter(rated = 0.0, days = 5))))
        assertNull(cycleOnly.remainingLabel)
    }

    @Test
    fun sensorCheckNeedsASensorAndTheServersDays() {
        val sample = DashboardFixtures.kitchenPurifier(today, now)
        assertNull(sensorCheckMessage(sample))
        assertNull(sensorCheckMessage(sample.copy(sensors = emptyList(), noDrawDays = 5)))
        val withSensor = sample.copy(sensors = listOf(PurifierSensor("d1", "A1B2C3E0EFF4")))
        assertNull(sensorCheckMessage(withSensor))
        // No threshold in the app: any number from the server counts.
        assertEquals(
            "1일 동안 물 사용이 감지되지 않았어요. 센서가 떨어지지 않았는지 확인해 주세요.",
            sensorCheckMessage(withSensor.copy(noDrawDays = 1)),
        )
    }

    @Test
    fun forecastMatchesFigmaSampleWithCompanionFilter() {
        // Figma 74:298: 11/10 replacement, D-12, 50 L left, 11/3 purchase date, companion 17 days later.
        val snapshot = snapshotWith(
            sampleFilter(id = "b", stage = 2, days = 29),
            sampleFilter(days = 12, remainingL = 50.0),
        )
        val forecast = assertNotNull(replacementForecast(snapshot))
        assertEquals("a", forecast.filterId)
        assertEquals("9월 22일(화) 교체 예상", forecast.headline)
        assertEquals(listOf("1단 세디먼트", "D-12", "남은 양 50L"), forecast.chips)
        assertEquals("필터 준비 권장일 9월 15일(화)", forecast.purchaseLine)
        assertEquals("함께 갈면 좋은 필터 2단 세디먼트 (17일 차이)", forecast.companionLine)
    }

    @Test
    fun forecastDropsMissingParts() {
        assertNull(replacementForecast(snapshotWith()))
        val single = assertNotNull(replacementForecast(snapshotWith(sampleFilter(rated = 0.0, days = 0))))
        assertEquals(listOf("1단 세디먼트", "D-day"), single.chips)
        assertNull(single.companionLine)
    }

    private fun snapshotWith(vararg filters: FilterSnapshot) =
        buildDashboardSnapshot(DashboardFixtures.kitchenPurifier(today, now), now, timeZone)
            .copy(today = today, filters = filters.toList())

    private fun sampleFilter(
        id: String = "a",
        stage: Int = 1,
        usageL: Double = 1_000.0,
        rated: Double = 1_500.0,
        remainingL: Double = rated - usageL,
        percent: Double = 50.0,
        days: Int = 30,
    ): FilterSnapshot {
        val date = today.plus(days, DateTimeUnit.DAY)
        return FilterSnapshot(
            id = id,
            stage = stage,
            name = "세디먼트",
            ratedCapacityL = rated,
            baselineL = 0.0,
            usageL = usageL,
            remainingL = remainingL,
            exhaustionPercent = percent,
            remainingDays = days,
            estimatedDate = date,
            excessL = 0.0,
            excessDays = 0,
            colorLevel = FilterColorLevel.SAFE,
            showReplacementRequest = false,
        )
    }
}
