package com.senplo.plocare.ui.consumer

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.PurifierRepository
import com.senplo.plocare.domain.filter.ReplacementSource
import com.senplo.plocare.domain.filter.VisitTicket
import com.senplo.plocare.navigation.CONSUMER_DEVICE_ID_KEY
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.PurifierServer
import com.senplo.plocare.network.serverFailureMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestDraft
import com.senplo.plocare.ui.consumer.mypage.ContactAddressDraft
import kotlin.time.Clock
import kotlin.time.Instant

/** Whether the purifier list is usable; sample data is always [Ready]. */
sealed interface DeviceLoadState {
    data object Loading : DeviceLoadState

    data object Ready : DeviceLoadState

    data class Failed(val message: String) : DeviceLoadState
}

/** With a [server] the purifiers come from it; without one the session runs on the sample purifiers. */
class ConsumerDeviceSession(
    private val savedStateHandle: SavedStateHandle,
    val timeZone: TimeZone = TimeZone.currentSystemDefault(),
    now: Instant = Clock.System.now(),
    private val server: PurifierServer? = null,
    val repository: PurifierRepository = PurifierRepository(
        if (server == null) DashboardFixtures.devices(now, timeZone) else emptyList(),
    ),
) : ViewModel() {
    val devices: StateFlow<List<PurifierDevice>> = repository.devices

    private val _loadState = MutableStateFlow(if (server == null) DeviceLoadState.Ready else DeviceLoadState.Loading)
    val loadState: StateFlow<DeviceLoadState> = _loadState.asStateFlow()

    private val _now = MutableStateFlow(now)
    val now: StateFlow<Instant> = _now.asStateFlow()

    val selectedId: StateFlow<String> = savedStateHandle.getStateFlow(
        CONSUMER_DEVICE_ID_KEY,
        devices.value.firstOrNull()?.id.orEmpty(),
    )

    private val _contact = MutableStateFlow<ContactAddressDraft?>(null)

    /** Contact and address live only as long as the app runs; the server does not store them. */
    internal val contact: StateFlow<ContactAddressDraft?> = _contact.asStateFlow()

    internal fun saveContact(contact: ContactAddressDraft) {
        _contact.value = contact
    }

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

    /** Reads the purifiers again. A failure keeps the last list and is reported in [loadState]. */
    suspend fun refresh(at: Instant = Clock.System.now()) {
        if (server == null) {
            _now.value = at
            if (devices.value.isNotEmpty()) repository.refreshTelemetry(selectedDevice().id, at)
            return
        }
        _loadState.value = try {
            repository.setDevices(server.load())
            _now.value = at
            DeviceLoadState.Ready
        } catch (e: ApiException) {
            DeviceLoadState.Failed(e.serverFailureMessage())
        }
    }

    /** No screen calls this yet: the approved design has no self-replacement entry. */
    suspend fun replaceSelectedFilter(filterId: String) {
        if (server != null) {
            server.replaceFilters(selectedDevice().id, listOf(filterId))
            refresh()
            return
        }
        repository.recordReplacement(
            selectedDevice().id,
            listOf(filterId),
            Clock.System.now().toLocalDateTime(timeZone).date,
            ReplacementSource.SELF,
        )
    }

    internal fun requestVisit(draft: VisitRequestDraft) {
        // The local ticket holds one slot; the first preference stands in until center confirmation exists.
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
    }

    /** Returns a message when the purifier could not be removed; it then stays in the list. */
    suspend fun removeDevice(id: String): String? {
        try {
            server?.remove(id)
        } catch (e: ApiException) {
            return e.serverFailureMessage()
        }
        repository.removeDevice(id)
        if (selectedId.value == id) {
            devices.value.firstOrNull()?.let { savedStateHandle[CONSUMER_DEVICE_ID_KEY] = it.id }
        }
        return null
    }
}
