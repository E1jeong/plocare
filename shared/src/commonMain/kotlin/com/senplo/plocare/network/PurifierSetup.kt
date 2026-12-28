package com.senplo.plocare.network

import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.ManagementType
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

data class PurifierSetupFilter(
    val stage: Int,
    val name: String,
    val type: FilterType,
    val ratedCapacityL: Double? = null,
    val cycleMonths: Int? = null,
)

/** What the settings wizard registers for a purifier. */
data class PurifierSetupInput(
    val nickname: String?,
    val modelCode: String,
    val managementType: ManagementType,
    val pressureKgf: Double?,
    /** Null for a catalog model: the server then registers the maker's filters for the management type. */
    val filters: List<PurifierSetupFilter>?,
    /** New cycles by filter ID when the management type of a registered purifier changes; null clears a cycle. */
    val newCycles: Map<String, Int?> = emptyMap(),
    /** Day the current filters started; null for today. The server takes it only for a new purifier. */
    val installedOn: LocalDate? = null,
)

/** The sensor did not register with the server in time, or its claim token expired. */
class SensorRegistrationException : Exception("The sensor did not register with the server")

/**
 * Server side of the settings wizard (server design C5): the purifier is registered first, then a one-time
 * claim token goes to the sensor over BLE, and the setup is complete once the server reports the sensor.
 */
class PurifierSetup(
    private val api: PloCareApi,
    private val registrationTimeout: Duration = 60.seconds,
    private val pollInterval: Duration = 3.seconds,
    /** Gets the ID of the purifier this registered, and null once it is deleted, as soon as the server answered. */
    private val onCreatedChange: (purifierId: String?) -> Unit = {},
) {
    private var created: Pair<String, PurifierSetupInput>? = null

    /**
     * Registers the purifier, or updates [purifierId] when it exists, and returns its ID. The server cannot
     * change a model, so going back to another model in the same wizard run replaces the purifier that the run
     * registered; that purifier has no sensor or usage yet. So do another management type of a catalog model and
     * another start day, because the server sets the filters only when it registers the purifier.
     */
    suspend fun save(purifierId: String?, input: PurifierSetupInput): String {
        if (purifierId != null) {
            update(purifierId, input)
            return purifierId
        }
        created?.let { (id, earlier) ->
            val sameFilters = earlier.modelCode == input.modelCode && earlier.filters == input.filters &&
                earlier.installedOn == input.installedOn &&
                (input.filters != null || earlier.managementType == input.managementType)
            if (sameFilters) {
                if (earlier != input) update(id, input)
                created = id to input
                return id
            }
            api.deletePurifier(id)
            created = null
            onCreatedChange(null)
        }
        val id = api.createPurifier(
            CreatePurifierRequest(
                managementType = input.managementType.toApi(),
                nickname = input.nickname?.trim()?.takeIf { it.isNotEmpty() },
                modelCode = input.modelCode,
                prvPressureCkgfCm2 = input.pressureKgf?.let(::prvPressureCkgf),
                installedOn = input.installedOn,
                filters = input.filters?.map {
                    FilterInput(
                        stage = it.stage,
                        name = it.name,
                        filterType = it.type.toApi(),
                        cycleMonths = it.cycleMonths,
                        ratedCapacityMl = it.ratedCapacityL?.let { liters -> (liters * 1_000).toLong() },
                    )
                },
            ),
        ).id
        created = id to input
        onCreatedChange(id)
        return id
    }

    suspend fun createClaim(purifierId: String): CreateClaimResponse = api.createClaim(purifierId)

    /** Waits until the sensor has used the claim; throws [SensorRegistrationException] when it does not. */
    suspend fun awaitRegistration(claimId: String) {
        val started = TimeSource.Monotonic.markNow()
        while (started.elapsedNow() < registrationTimeout) {
            val status = try {
                api.claimStatus(claimId)
            } catch (_: ApiException.Offline) {
                // The phone may switch networks during the setup; keep asking until the timeout.
                ClaimStatus.PENDING
            }
            when (status) {
                ClaimStatus.REGISTERED -> return
                ClaimStatus.EXPIRED -> throw SensorRegistrationException()
                ClaimStatus.PENDING -> delay(pollInterval)
            }
        }
        throw SensorRegistrationException()
    }

    private suspend fun update(id: String, input: PurifierSetupInput) {
        api.updatePurifier(
            id,
            UpdatePurifierRequest(
                managementType = input.managementType.toApi(),
                prvPressureCkgfCm2 = input.pressureKgf?.let(::prvPressureCkgf),
                filters = input.newCycles.map { (id, months) -> FilterCycleInput(id, months) }
                    .takeIf { it.isNotEmpty() },
            ),
        )
    }
}
