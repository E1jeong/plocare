package com.senplo.plocare.network

import com.senplo.plocare.domain.filter.FilterCartridge
import com.senplo.plocare.domain.filter.FilterReplacementRecord
import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.FiltrationType
import com.senplo.plocare.domain.filter.FilterStagePreset
import com.senplo.plocare.domain.filter.MakerGroup
import com.senplo.plocare.domain.filter.ManagementType
import com.senplo.plocare.domain.filter.ModelPreset
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.PurifierModelCatalogEntry
import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.domain.filter.ReplacedFilter
import com.senplo.plocare.domain.filter.ReplacementSource
import com.senplo.plocare.sensor.SensorCalibration
import kotlin.time.Clock
import kotlinx.datetime.LocalDate
import kotlinx.datetime.UtcOffset
import kotlinx.datetime.asTimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.roundToInt
import kotlin.time.Instant

/** The server's calendar days are days in Korea; a fixed offset needs no time zone database on the Web. */
private val serverTimeZone = UtcOffset(hours = 9).asTimeZone()

/** The calendar day by which the server checks dates. */
fun serverToday(now: Instant = Clock.System.now()): LocalDate = now.toLocalDateTime(serverTimeZone).date

private const val ML_PER_LITER = 1_000.0

/** Name of a purifier registered without one. */
const val DEFAULT_PURIFIER_NAME = "내 정수기"

/** The domain calculates in liters and kgf/cm²; the server's mL and hundredths of kgf/cm² are converted only here. */
fun PurifierResponse.toDevice(usage: PurifierUsageResponse, replacements: List<ReplacementResponse>): PurifierDevice =
    PurifierDevice(
        id = id,
        nickname = nickname?.takeIf { it.isNotBlank() } ?: DEFAULT_PURIFIER_NAME,
        installedOn = installedOn ?: Instant.fromEpochSeconds(createdAt).toLocalDateTime(serverTimeZone).date,
        householdSize = householdSize ?: 1,
        totalCumulativeL = usage.totalMl / ML_PER_LITER,
        dailyAvgL = usage.dailyAvgMl / ML_PER_LITER,
        recentDailyUsageL = usage.recentDaily.map { it.volMl / ML_PER_LITER },
        todayUsageL = usage.todayMl / ML_PER_LITER,
        // Never seen counts as stale, like a sensor that stopped reporting.
        lastTelemetryAt = usage.lastSeenAt?.let(Instant::fromEpochSeconds) ?: Instant.DISTANT_PAST,
        filters = filters.map { it.toCartridge() },
        replacementHistory = replacements.map { it.toRecord() },
        modelCode = modelCode.orEmpty(),
        filtrationType = filtrationType?.toDomain() ?: FiltrationType.DIRECT,
        managementType = managementType.toDomain(),
        prvPressureKgf = prvPressureCkgfCm2?.let { it / 100.0 },
        sensors = devices.map { PurifierSensor(it.id, it.mac) },
        noDrawDays = usage.noDrawDays,
    )

private fun FilterResponse.toCartridge() = FilterCartridge(
    id = id,
    stage = stage,
    name = name,
    ratedCapacityL = (ratedCapacityMl ?: 0L) / ML_PER_LITER,
    baselineL = baselineMl / ML_PER_LITER,
    filterType = filterType.toDomain(),
    cycleMonths = cycleMonths,
    installedOrReplacedOn = installedOn,
)

private fun ReplacementResponse.toRecord() = FilterReplacementRecord(
    replacedOn = replacedOn,
    filterIds = emptyList(),
    filters = filters.map { ReplacedFilter(it.stage, it.name, it.filterType.toDomain()) },
    source = when (source) {
        ApiReplacementSource.SELF -> ReplacementSource.SELF
        ApiReplacementSource.PARTNER -> ReplacementSource.PARTNER
    },
    cumulativeL = totalMl / ML_PER_LITER,
    id = id,
    undoUntil = undoUntil?.let(Instant::fromEpochSeconds),
)

fun CatalogModelResponse.toDomain() = PurifierModelCatalogEntry(
    id = id,
    makerGroup = MakerGroup.valueOf(makerGroup.name),
    makerName = makerName,
    modelName = modelName,
    modelCode = modelCode,
    variantCodes = variantCodes,
    presets = presets.map { preset ->
        ModelPreset(
            preset.managementType?.toDomain(),
            preset.filters.sortedBy { it.stage }.map {
                FilterStagePreset(
                    it.stage,
                    it.name,
                    it.filterType.toDomain(),
                    it.cycleMonths,
                    it.ratedCapacityMl?.let { ml -> ml / ML_PER_LITER },
                )
            },
        )
    },
    filtrationType = filtrationType.toDomain(),
)

fun ApiFiltrationType.toDomain(): FiltrationType = FiltrationType.valueOf(name)

fun ApiManagementType.toDomain(): ManagementType = ManagementType.valueOf(name)

fun ManagementType.toApi(): ApiManagementType = ApiManagementType.valueOf(name)

fun ApiFilterType.toDomain(): FilterType = FilterType.valueOf(name)

fun FilterType.toApi(): ApiFilterType = ApiFilterType.valueOf(name)

/** 2.0 kgf/cm² is 200. */
fun prvPressureCkgf(kgf: Double): Int = (kgf * 100).roundToInt()

internal fun SensorCalibration.toRequest() = CalibrationRequest(refMl = volumeMl, onMs = onMillis, events = events)
