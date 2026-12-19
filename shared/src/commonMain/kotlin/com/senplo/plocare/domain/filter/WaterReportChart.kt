package com.senplo.plocare.domain.filter

import kotlinx.datetime.LocalDate
import kotlin.math.floor

data class WaterReportChart(
    val dailyUsageL: List<Double>,
    /** Null when no day is complete yet. */
    val averageL: Double?,
    val todayL: Double,
    val periodSumL: Double,
    val periodDays: Int,
)

/** Figma 05 history row (94:4602): `10.12`, a filter color square, the filters, and who replaced them. */
data class WaterReportHistoryItem(
    val dateLabel: String,
    val title: String,
    val filterType: FilterType,
    val sourceLabel: String,
)

fun buildWaterReportChart(device: PurifierDevice): WaterReportChart {
    val todayL = device.todayUsageL
    // Server data: the average covers complete days only, so a partial today does not lower it.
    val averaged = if (todayL == null) device.recentDailyUsageL.takeLast(14) else device.recentDailyUsageL
    val window = if (todayL == null) {
        device.recentDailyUsageL.takeLast(14)
    } else {
        device.recentDailyUsageL.takeLast(13) + todayL
    }
    return WaterReportChart(
        dailyUsageL = window,
        // The measured average: the 1 L/day floor of FilterLifeCalculator is only for the replacement forecast.
        averageL = if (averaged.isEmpty()) null else averaged.average(),
        todayL = window.lastOrNull() ?: 0.0,
        periodSumL = window.sum(),
        periodDays = window.size,
    )
}

fun buildWaterReportHistory(device: PurifierDevice): List<WaterReportHistoryItem> =
    device.replacementHistory.map { record ->
        val filters = device.replacedFilters(record)
        val title = when (filters.size) {
            0 -> "필터 교체"
            1 -> filters.single().let { "${it.stage}단 ${it.name}" }
            else -> "${filters.joinToString("•") { it.stage.toString() }}단 묶음 교체"
        }
        WaterReportHistoryItem(
            dateLabel = formatWaterReportDate(record.replacedOn),
            title = title,
            filterType = filters.firstOrNull()?.filterType ?: FilterType.UNSPECIFIED,
            sourceLabel = replacementSourceLabel(record.source),
        )
    }

/** The filters of one of this purifier's records: a server record carries them, a local one points to current filters. */
fun PurifierDevice.replacedFilters(record: FilterReplacementRecord): List<ReplacedFilter> =
    record.filters.ifEmpty {
        record.filterIds.mapNotNull { id -> filters.find { it.id == id } }
            .map { ReplacedFilter(it.stage, it.name, it.filterType) }
    }

fun replacementSourceLabel(source: ReplacementSource): String = when (source) {
    ReplacementSource.SELF -> "직접 교체"
    ReplacementSource.PARTNER -> "방문 케어"
}

fun formatWaterReportDecimal(value: Double): String {
    val tenths = if (value >= 0.0) {
        floor(value * 10.0 + 0.5).toInt()
    } else {
        -floor(-value * 10.0 + 0.5).toInt()
    }
    return if (tenths % 10 == 0) (tenths / 10).toString() else "${tenths / 10}.${kotlin.math.abs(tenths) % 10}"
}

/** Figma `10.12`: month without padding, two-digit day. */
internal fun formatWaterReportDate(date: LocalDate): String {
    val day = date.day.toString().padStart(2, '0')
    return "${date.month.ordinal + 1}.$day"
}
