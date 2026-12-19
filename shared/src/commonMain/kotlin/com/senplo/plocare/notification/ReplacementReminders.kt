package com.senplo.plocare.notification

import com.russhwolf.settings.Settings
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.buildDashboardSnapshot
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanMonthDay
import com.senplo.plocare.ui.consumer.dashboard.formatKoreanWeekday
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock
import kotlin.time.Instant

/** The expected replacement day of one filter, as the app or the daily check last calculated it. */
@Serializable
data class PlannedReplacement(
    val purifierId: String,
    val purifierName: String,
    val filterId: String,
    val stage: Int,
    val filterName: String,
    val date: LocalDate,
)

/** One notification; a purifier has at most one, so a newer one replaces it. */
data class ReplacementNotification(val purifierId: String, val title: String, val text: String)

/** Runs the daily check while the app is closed. */
interface ReminderScheduler {
    /** Starts the daily check unless it already runs. */
    fun start()

    /** Stops the check and removes the notifications that are still shown. */
    fun stop()
}

/** Filters without a replacement day ([com.senplo.plocare.domain.filter.FilterSnapshot.hasSchedule]) are left out. */
internal fun plannedReplacements(devices: List<PurifierDevice>, now: Instant, timeZone: TimeZone): List<PlannedReplacement> =
    devices.flatMap { device ->
        buildDashboardSnapshot(device, now, timeZone).filters.filter { it.hasSchedule }.map {
            PlannedReplacement(device.id, device.nickname, it.id, it.stage, it.name, it.effectiveDate)
        }
    }

/** A filter is announced twice: once within [REMINDER_LEAD_DAYS] days before its day, and once from that day on. */
private fun PlannedReplacement.reminderKey(today: LocalDate): String? {
    val daysLeft = date.toEpochDays() - today.toEpochDays()
    return when {
        daysLeft <= 0 -> "$filterId/due"
        daysLeft <= REMINDER_LEAD_DAYS -> "$filterId/soon"
        else -> null
    }
}

internal const val REMINDER_LEAD_DAYS = 7

/** The setting, the planned days, and what was already announced. Kept on the phone; [clear] runs when the user signs out. */
class ReplacementReminders(
    private val settings: Settings,
    private val scheduler: ReminderScheduler,
    private val timeZone: TimeZone = TimeZone.currentSystemDefault(),
    private val now: () -> Instant = { Clock.System.now() },
) {
    private val _enabled = MutableStateFlow(settings.getBoolean(ENABLED_KEY, false))
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    fun setEnabled(enabled: Boolean, devices: List<PurifierDevice>) {
        settings.putBoolean(ENABLED_KEY, enabled)
        _enabled.value = enabled
        if (enabled) update(devices) else clear()
    }

    /** Takes the latest replacement days; also starts the check again after a new sign-in. */
    fun update(devices: List<PurifierDevice>) {
        if (!_enabled.value) return
        val plan = plannedReplacements(devices, now(), timeZone)
        settings.putString(PLAN_KEY, Json.encodeToString(plan))
        // A replaced filter never comes back, except by an undo, and then it may be announced again.
        val filterIds = plan.map { it.filterId }.toSet()
        saveSent(sent().filter { it.substringBeforeLast('/') in filterIds }.toSet())
        scheduler.start()
    }

    /** Forgets the purifiers and stops the check; the setting stays for the next sign-in on this phone. */
    fun clear() {
        scheduler.stop()
        settings.remove(PLAN_KEY)
        settings.remove(SENT_KEY)
    }

    /** What to announce today. Each filter appears once per stage, so call [markSent] after showing them. */
    fun due(): List<ReplacementNotification> = if (!_enabled.value) {
        emptyList()
    } else {
        duePlans().groupBy { it.purifierId }.map { (id, plans) -> notification(id, plans.sortedBy { it.date }, today()) }
    }

    fun markSent() = saveSent(sent() + duePlans().mapNotNull { it.reminderKey(today()) })

    private fun duePlans(): List<PlannedReplacement> {
        val sent = sent()
        return plan().filter { plan -> plan.reminderKey(today())?.let { it !in sent } == true }
    }

    private fun today(): LocalDate = now().toLocalDateTime(timeZone).date

    private fun plan(): List<PlannedReplacement> = settings.getStringOrNull(PLAN_KEY)
        ?.let { runCatching { Json.decodeFromString<List<PlannedReplacement>>(it) }.getOrNull() }
        .orEmpty()

    private fun sent(): Set<String> = settings.getStringOrNull(SENT_KEY)
        ?.let { runCatching { Json.decodeFromString<Set<String>>(it) }.getOrNull() }
        .orEmpty()

    private fun saveSent(keys: Set<String>) = settings.putString(SENT_KEY, Json.encodeToString(keys))

    private companion object {
        const val ENABLED_KEY = "plocare.reminders.enabled"
        const val PLAN_KEY = "plocare.reminders.plan"
        const val SENT_KEY = "plocare.reminders.sent"
    }
}

private fun notification(purifierId: String, plans: List<PlannedReplacement>, today: LocalDate): ReplacementNotification {
    val name = plans.first().purifierName
    return ReplacementNotification(
        purifierId = purifierId,
        title = if (plans.first().date <= today) "$name 필터를 교체할 때가 됐어요" else "$name 필터 교체가 가까워요",
        text = plans.joinToString("\n") { plan ->
            val day = if (plan.date <= today) {
                "교체 시기가 지났어요".takeIf { plan.date < today } ?: "오늘 교체 예정"
            } else {
                "${formatKoreanMonthDay(plan.date)}(${formatKoreanWeekday(plan.date)}) 교체 예상"
            }
            "${plan.stage}단 ${plan.filterName} • $day"
        },
    )
}
