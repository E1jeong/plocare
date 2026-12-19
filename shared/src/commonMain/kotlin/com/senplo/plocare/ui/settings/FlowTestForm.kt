package com.senplo.plocare.ui.settings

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
