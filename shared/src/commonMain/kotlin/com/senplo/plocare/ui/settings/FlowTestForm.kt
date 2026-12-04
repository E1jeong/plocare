package com.senplo.plocare.ui.settings

internal enum class FlowTestPhase { READY, RUNNING, DONE }

internal const val FLOW_TEST_MILLIS = 60_000L

/** Sample flow until the sensor stream exists (NV-06); the screen labels it as not measured. */
internal const val SAMPLE_FLOW_L_PER_MIN = 1.5

/** Sample liters that would have flowed after [elapsedMillis] at [SAMPLE_FLOW_L_PER_MIN]. */
internal fun sampleFlowTestLiters(elapsedMillis: Long): Double =
    SAMPLE_FLOW_L_PER_MIN * elapsedMillis.coerceIn(0L, FLOW_TEST_MILLIS) / FLOW_TEST_MILLIS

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
