package com.senplo.plocare.ui.partner

import com.senplo.plocare.domain.filter.DashboardSnapshot
import com.senplo.plocare.domain.filter.FilterLifeCalculator
import kotlin.time.Instant

internal data class SensorDiagnosticsDraft(
    val clampSeated: Boolean,
    val noLeak: Boolean,
    val commsObserved: Boolean,
)

internal data class SensorDiagnosticsView(
    val deviceNickname: String,
    val deviceId: String,
    val installedOn: String,
    val telemetryLabel: String,
    val telemetryFresh: Boolean,
    val wifiLabel: String,
    val nbiotLabel: String,
    val signalLabel: String,
)

internal fun sensorDiagnosticsView(
    snapshot: DashboardSnapshot,
    now: Instant,
): SensorDiagnosticsView {
    val device = snapshot.device
    val elapsed = now - device.lastTelemetryAt
    val minutes = elapsed.inWholeMinutes
    val hours = elapsed.inWholeHours
    val stale = snapshot.sensorStale || hours >= FilterLifeCalculator.SENSOR_STALE_HOURS
    val telemetryLabel = when {
        stale -> "24시간 이상 미수신"
        minutes < 1L -> "방금 전"
        minutes < 60L -> "${minutes}분 전"
        else -> "${hours}시간 전"
    }
    return SensorDiagnosticsView(
        deviceNickname = device.nickname,
        deviceId = device.id,
        installedOn = device.installedOn.toString().replace('-', '.'),
        telemetryLabel = telemetryLabel,
        telemetryFresh = !stale,
        wifiLabel = if (stale) "24시간 이상 미수신" else "수신 기록 있음",
        nbiotLabel = "연결 안 됨",
        signalLabel = "실시간 신호 강도는 측정하지 않아요",
    )
}

internal fun validateSensorDiagnostics(draft: SensorDiagnosticsDraft): String? = when {
    !draft.clampSeated || !draft.noLeak || !draft.commsObserved ->
        "현장 육안 확인을 모두 표시해 주세요"
    else -> null
}

internal fun diagnosticsConfirmationTitle(): String = "점검 내용을 확인했어요"

internal fun diagnosticsConfirmationDetail(): String =
    "눈으로 확인한 내용이에요. 실시간 센서 값은 읽지 않았고, 서버에 저장되지 않아요."
