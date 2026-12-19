package com.senplo.plocare.ui.consumer.filtercare

import com.senplo.plocare.domain.filter.ReplacedFilter
import kotlin.time.Instant

internal enum class VisitStatus(val label: String) {
    REQUESTED("요청 접수"),
    CONFIRMED("예약 확정"),
    COMPLETED("방문 완료"),
    CANCELLED("취소됨"),
    ;

    /** The visit still has to happen; a purifier has at most one such visit. */
    val isOpen: Boolean get() = this == REQUESTED || this == CONFIRMED
}

/** A visit request of the signed-in user. */
internal data class Visit(
    val id: String,
    val status: VisitStatus,
    /** Null once the purifier is deleted. */
    val purifierId: String?,
    val purifierName: String?,
    val filters: List<ReplacedFilter>,
    /** In priority order. */
    val preferences: List<VisitPreference>,
    val requestedAt: Instant,
)

/** `12월 22일(화) 오전`. */
internal fun VisitPreference.label(): String = "${visitPreferenceLabel(date)} ${window.label}"

internal fun List<Visit>.openVisit(purifierId: String): Visit? = find { it.purifierId == purifierId && it.status.isOpen }

/** The result of sending a visit request; each refusal leads to its own next step. */
internal sealed interface VisitRequestResult {
    data object Sent : VisitRequestResult

    /** The server has no phone number or address yet. */
    data object ContactRequired : VisitRequestResult

    /** This purifier already has a requested or confirmed visit. */
    data object AlreadyOpen : VisitRequestResult

    /** A chosen filter was replaced meanwhile; the purifiers have been read again. */
    data object FiltersChanged : VisitRequestResult

    data class Failed(val message: String) : VisitRequestResult
}
