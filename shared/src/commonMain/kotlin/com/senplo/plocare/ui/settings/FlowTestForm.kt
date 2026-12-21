package com.senplo.plocare.ui.settings

import com.senplo.plocare.domain.filter.FiltrationType
import com.senplo.plocare.domain.filter.PurifierDevice

internal const val FLOW_TEST_MILLIS = 60_000L

/** Whole seconds left, rounded up so the counter shows 60 at start and 0 only at the end. */
internal fun flowTestSecondsLeft(elapsedMillis: Long): Int {
    val left = (FLOW_TEST_MILLIS - elapsedMillis.coerceIn(0L, FLOW_TEST_MILLIS))
    return ((left + 999) / 1_000).toInt()
}

/** One decimal place, e.g. `0.8`, `1.5`. */
internal fun formatOneDecimal(value: Double): String {
    val tenths = kotlin.math.round(value * 10).toLong()
    return "${tenths / 10}.${tenths % 10}"
}

/** `4:05` */
internal fun formatMinutesSeconds(seconds: Int): String = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

/**
 * Tank purifiers must not show liters or a flow rate of one draw (`한계6`): the sensor sees the tank refill, not the
 * user's draw. [device] is null for a purifier that the wizard has just registered; its catalog model is in [draft].
 */
internal fun flowTestShowsAmount(device: PurifierDevice?, draft: SettingsDraft?): Boolean =
    listOfNotNull(device?.filtrationType, draft?.knownModel?.catalog?.filtrationType).all(FiltrationType::supportsSinglePourReadout)

/** Text of a result without numbers; null when the liters are shown instead. */
internal fun flowTestNotice(result: FlowTestResult, showsAmount: Boolean): String? = when (result) {
    is FlowTestResult.Measured -> null
    is FlowTestResult.Uncalibrated ->
        "물이 ${(result.waterMillis + 500) / 1_000}초 동안 감지됐어요. 유량 보정을 하기 전이라 양은 아직 계산할 수 없어요."
    FlowTestResult.WaterDetected -> "물이 감지됐어요. 센서가 잘 작동하고 있어요."
    FlowTestResult.NoWater -> if (showsAmount) {
        "물이 감지되지 않았어요. 물을 틀었는지, 센서가 관에 붙어 있는지 확인하고 다시 테스트해 주세요."
    } else {
        "물이 감지되지 않았어요. 탱크에 물이 다시 찰 때만 감지되니, 물을 더 받은 뒤 다시 테스트해 주세요."
    }
    FlowTestResult.SensorRestarted -> "테스트 중에 센서가 다시 시작해서 계산할 수 없어요. 다시 테스트해 주세요."
}

internal enum class CalibrationOffer { HIDDEN, BLOCKED, AVAILABLE }

/**
 * A calibration compares the water in the cup with the water at the sensor. Behind a tank these differ, so it would
 * store a wrong flow rate.
 */
internal fun calibrationOffer(state: FlowTestState, isRegisteredSensor: Boolean, showsAmount: Boolean): CalibrationOffer = when {
    !isRegisteredSensor || (state != FlowTestState.Ready && state !is FlowTestState.Done) -> CalibrationOffer.HIDDEN
    showsAmount -> CalibrationOffer.AVAILABLE
    else -> CalibrationOffer.BLOCKED
}

internal const val TANK_TEST_MESSAGE =
    "탱크형 정수기는 탱크에 물이 다시 찰 때 센서가 감지해요. 그래서 흐른 양 대신 물이 감지되는지만 확인해요."

internal const val TANK_CALIBRATION_MESSAGE =
    "탱크형은 유량 보정을 할 수 없어요. 컵에 받은 물과 센서를 지나간 물의 양이 달라요."
