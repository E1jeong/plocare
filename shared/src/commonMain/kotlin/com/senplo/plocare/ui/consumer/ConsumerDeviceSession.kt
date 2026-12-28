package com.senplo.plocare.ui.consumer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.PURIFIER_NAME_LIMIT
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.PurifierRepository
import com.senplo.plocare.domain.filter.ReplacementSource
import com.senplo.plocare.domain.filter.VisitTicket
import com.senplo.plocare.navigation.CONSUMER_DEVICE_ID_KEY
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.PurifierServer
import com.senplo.plocare.network.serverFailureMessage
import com.senplo.plocare.notification.ReplacementReminders
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestResult
import com.senplo.plocare.ui.settings.ModelCatalogStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestDraft
import kotlin.time.Clock
import kotlin.time.Instant

/** Whether the purifier list is usable; sample data is always [Ready]. */
sealed interface DeviceLoadState {
    data object Loading : DeviceLoadState

    data object Ready : DeviceLoadState

    /** [keepsEmptyList]: the read before found no purifier, and that screen stays with what the user has open on it. */
    data class Failed(val message: String, val keepsEmptyList: Boolean = false) : DeviceLoadState
}

/** The server's answer when a filter to replace is no longer installed, or a replacement can no longer be undone. */
private const val CONFLICT = 409
private const val NOT_FOUND = 404

internal const val UNDO_TOO_LATE_MESSAGE = "24시간이 지났거나 필터를 다시 교체해서 취소할 수 없어요."

internal const val FILTERS_CHANGED_MESSAGE = "필터 정보가 바뀌어 다시 불러왔어요. 확인한 뒤 다시 기록해 주세요."

/** With a [server] the purifiers come from it; without one the session runs on the sample purifiers. */
class ConsumerDeviceSession(
    private val savedStateHandle: SavedStateHandle,
    val timeZone: TimeZone = TimeZone.currentSystemDefault(),
    now: Instant = Clock.System.now(),
    private val server: PurifierServer? = null,
    accountServer: AccountServer? = null,
    /** Null on sample data and on platforms without notifications. */
    val reminders: ReplacementReminders? = null,
    val repository: PurifierRepository = PurifierRepository(
        if (server == null) DashboardFixtures.devices(now, timeZone) else emptyList(),
    ),
) : ViewModel() {
    val devices: StateFlow<List<PurifierDevice>> = repository.devices

    /** Null on sample data. */
    val catalog: ModelCatalogStore? = server?.let { ModelCatalogStore(it::catalog) }

    private val _loadState = MutableStateFlow(if (server == null) DeviceLoadState.Ready else DeviceLoadState.Loading)
    val loadState: StateFlow<DeviceLoadState> = _loadState.asStateFlow()

    private val _now = MutableStateFlow(now)
    val now: StateFlow<Instant> = _now.asStateFlow()

    val selectedId: StateFlow<String> = savedStateHandle.getStateFlow(
        CONSUMER_DEVICE_ID_KEY,
        devices.value.firstOrNull()?.id.orEmpty(),
    )

    internal val account = AccountSession(accountServer)

    fun selectedDevice(): PurifierDevice =
        repository.device(selectedId.value) ?: devices.value.first()

    fun select(id: String) {
        if (repository.device(id) != null) {
            savedStateHandle[CONSUMER_DEVICE_ID_KEY] = id
        }
    }

    /** Selects a purifier that the next [refresh] brings. */
    fun selectAfterRefresh(id: String) {
        savedStateHandle[CONSUMER_DEVICE_ID_KEY] = id
    }

    /** Successful reads, so that a read that fails late can tell whether another one succeeded meanwhile. */
    private var successfulReads = 0
    private val readOrder = ReadOrder()

    /** Changes that the server accepted and the list already shows. */
    private var localChanges = 0

    /** [refresh] when the user comes back to the app: what they see and have open stays. */
    suspend fun refreshOnReturn() {
        // Without a choice the first purifier shows, and one added on another phone would take its place.
        if (selectedId.value.isEmpty()) devices.value.firstOrNull()?.let { select(it.id) }
        val before = loadState.value
        val knownEmpty = devices.value.isEmpty() &&
            (before == DeviceLoadState.Ready || (before as? DeviceLoadState.Failed)?.keepsEmptyList == true)
        read(Clock.System.now(), keepsEmptyList = knownEmpty)
    }

    /**
     * Reads the purifiers again. A failure keeps the last list and is reported in [loadState], unless an overlapping
     * read succeeded after this one started. A read that started before a successful one and ends after it changes
     * nothing.
     */
    suspend fun refresh(at: Instant = Clock.System.now()) = read(at, keepsEmptyList = false)

    private suspend fun read(at: Instant, keepsEmptyList: Boolean) {
        if (server == null) {
            _now.value = at
            if (devices.value.isNotEmpty()) repository.refreshTelemetry(selectedDevice().id, at)
            return
        }
        val readsAtStart = successfulReads
        try {
            var number: Int
            var changesAtStart: Int
            var loaded: List<PurifierDevice>
            do {
                number = readOrder.start()
                changesAtStart = localChanges
                loaded = server.load()
                // The user changed a purifier meanwhile, so this answer can still have it as it was.
            } while (localChanges != changesAtStart)
            if (!readOrder.succeed(number)) return
            repository.setDevices(loaded)
            reminders?.update(devices.value)
            _now.value = at
            successfulReads++
            _loadState.value = DeviceLoadState.Ready
        } catch (e: ApiException) {
            if (successfulReads == readsAtStart) {
                _loadState.value = DeviceLoadState.Failed(e.serverFailureMessage(), keepsEmptyList)
            }
        }
    }

    /**
     * Records that the user replaced these filters of the selected purifier on [replacedOn], or today when null.
     * Returns a message when nothing was recorded.
     */
    suspend fun replaceFilters(filterIds: List<String>, replacedOn: LocalDate? = null): String? {
        val deviceId = selectedDevice().id
        val knownRecords = selectedDevice().replacementHistory.mapNotNull { it.id }
        lastReplacement = null
        try {
            server?.replaceFilters(deviceId, filterIds, replacedOn)
        } catch (e: ApiException) {
            if ((e as? ApiException.Status)?.code != CONFLICT) return e.serverFailureMessage()
            // A chosen filter was already replaced, e.g. on another phone or by a request whose answer was lost.
            refresh()
            return (loadState.value as? DeviceLoadState.Failed)?.message ?: FILTERS_CHANGED_MESSAGE
        }
        // Shows the replacement even when the refresh, which brings the new filter IDs, fails. A refresh that ran
        // meanwhile can have brought them already.
        if (repository.device(deviceId)?.filters.orEmpty().map { it.id }.containsAll(filterIds)) {
            localChanges++
            repository.recordReplacement(
                deviceId,
                filterIds,
                replacedOn ?: Clock.System.now().toLocalDateTime(timeZone).date,
                ReplacementSource.SELF,
            )
        }
        if (server != null) refresh()
        // The history is sorted by the replacement day, so a record of an earlier day is not always the first.
        lastReplacement = repository.device(deviceId)?.replacementHistory.orEmpty()
            .filter { it.id != null && it.undoUntil != null && it.id !in knownRecords }
            .maxByOrNull { it.undoUntil!! }
            ?.let { deviceId to it.id!! }
        return null
    }

    /** Purifier and record of the last [replaceFilters]. */
    private var lastReplacement: Pair<String, String>? = null

    /** Takes the last [replaceFilters] back, also after another purifier was selected; null when the server offers no undo. */
    fun undoLastReplacement(): (suspend () -> String?)? =
        lastReplacement?.let { (deviceId, recordId) -> { undoReplacement(deviceId, recordId) } }

    /** Takes a mistaken record back; the earlier filters return. Returns a message when it stays. */
    suspend fun undoReplacement(deviceId: String, replacementId: String): String? {
        val failure = try {
            server?.undoReplacement(deviceId, replacementId)
            null
        } catch (e: ApiException) {
            when ((e as? ApiException.Status)?.code) {
                // Already undone, e.g. on another phone or by a request whose answer was lost.
                NOT_FOUND -> null
                CONFLICT -> UNDO_TOO_LATE_MESSAGE
                else -> return e.serverFailureMessage()
            }
        }
        refresh()
        return failure
    }

    /** Requests a visit for the selected purifier; on sample data it only leaves a local ticket. */
    internal suspend fun requestVisit(draft: VisitRequestDraft): VisitRequestResult {
        if (server != null) {
            val result = account.requestVisit(selectedDevice().id, draft)
            if (result == VisitRequestResult.FiltersChanged) refresh()
            return result
        }
        // The local ticket holds one slot, the first preference.
        val first = requireNotNull(draft.preferences.firstOrNull()) { "No visit preference" }
        repository.requestVisit(
            selectedDevice().id,
            VisitTicket(
                first.date, first.window.startHour, 0, null, draft.selectedFilterIds.toList(),
                windowEndHour = first.window.endHour,
                contact = draft.contact.trim(),
                address = draft.address.trim(),
            ),
        )
        return VisitRequestResult.Sent
    }

    /** [name] is 1 to [PURIFIER_NAME_LIMIT] characters. Returns a message when the purifier kept its old name. */
    suspend fun renameDevice(id: String, name: String): String? {
        val trimmed = name.trim()
        try {
            server?.rename(id, trimmed)
        } catch (e: ApiException) {
            return e.serverFailureMessage()
        }
        localChanges++
        repository.renameDevice(id, trimmed)
        return null
    }

    /** Returns a message when the purifier could not be removed; it then stays in the list. */
    suspend fun removeDevice(id: String): String? {
        try {
            server?.remove(id)
        } catch (e: ApiException) {
            return e.serverFailureMessage()
        }
        localChanges++
        // An overlapping read can have brought the list without it already.
        if (repository.device(id) != null) repository.removeDevice(id)
        // The server cancelled the open visit of this purifier.
        account.loadVisits()
        if (selectedId.value == id) {
            devices.value.firstOrNull()?.let { savedStateHandle[CONSUMER_DEVICE_ID_KEY] = it.id }
        }
        return null
    }
}
