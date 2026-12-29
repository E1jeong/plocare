package com.senplo.plocare.network

import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.ManagementType
import com.senplo.plocare.domain.filter.PurifierModelCatalogEntry
import kotlinx.coroutines.delay
import kotlinx.datetime.LocalDate
import kotlin.math.roundToLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlin.uuid.Uuid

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
    /** The catalog model when [filters] is null; it tells which filters the server registers. */
    val catalog: PurifierModelCatalogEntry? = null,
)

/**
 * How far the registration of a new purifier got; at most one value is set. The wizard saves it with the screen and in
 * [RegistrationStore].
 */
data class RegistrationProgress(
    /** Key of a registration without an answer; the server may have registered the purifier. */
    val key: String? = null,
    val createdId: String? = null,
    /** A purifier that other answers replace; it may be deleted already. */
    val obsoleteId: String? = null,
) {
    // Keep the key out of logs.
    override fun toString(): String = "RegistrationProgress"
}

private const val NOT_FOUND = 404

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
    /** Where an earlier start of the wizard stopped. */
    progress: RegistrationProgress = RegistrationProgress(),
    /** Runs before a request that changes the progress leaves, and once its result is certain. */
    private val onProgress: (RegistrationProgress) -> Unit = {},
) {
    private var progress = progress
        set(value) {
            field = value
            onProgress(value)
        }
    private var created: Created? = null

    /** Purifiers that this run got a claim for; their sensor can be the user's own from this run. */
    private val claimed = mutableSetOf<String>()

    /** [inUse]: it had a sensor before this run set one up, e.g. from another phone, so it is never deleted. */
    private data class Created(val id: String, val input: PurifierSetupInput, val inUse: Boolean)

    /**
     * Registers the purifier, or updates [purifierId] when it exists, and returns its ID. The server cannot
     * change a model, so going back to another model in the same wizard run replaces the purifier that the run
     * registered; that purifier has no sensor or usage yet. So do another management type of a catalog model and
     * another start day, because the server sets the filters only when it registers the purifier. When another phone
     * connected a sensor to that purifier meanwhile, it stays, as one that was in use from the start.
     *
     * A registration whose answer was lost is repeated with the same key. The server then returns the purifier it
     * already has, and the same rules apply when the answers changed meanwhile.
     */
    suspend fun save(purifierId: String?, input: PurifierSetupInput): String {
        if (purifierId != null) {
            update(purifierId, input)
            return purifierId
        }
        created?.let { (id, earlier, inUse) ->
            val sameFilters = earlier.modelCode == input.modelCode && earlier.filters == input.filters &&
                earlier.installedOn == input.installedOn &&
                (input.filters != null || earlier.managementType == input.managementType)
            if (sameFilters) {
                if (earlier != input) update(id, input)
                created = Created(id, input, inUse)
                return id
            }
            created = null
            progress = RegistrationProgress(obsoleteId = id.takeUnless { inUse })
        }
        progress.key?.let { key ->
            val purifier = api.createPurifier(input.toRequest(key))
            val inUse = purifier.devices.isNotEmpty()
            if (purifier.canBecome(input)) {
                // The key stays until the update worked, so a retry compares again.
                if (purifier.needsUpdate(input)) update(purifier.id, input)
                return registered(purifier.id, input, inUse)
            }
            progress = RegistrationProgress(obsoleteId = purifier.id.takeUnless { inUse })
        }
        progress.obsoleteId?.let { deleteUnlessInUse(it) }
        // Always a new key: the one of a deleted purifier must not come back.
        val key = Uuid.random().toString()
        progress = RegistrationProgress(key = key)
        return registered(api.createPurifier(input.toRequest(key)).id, input)
    }

    private fun registered(id: String, input: PurifierSetupInput, inUse: Boolean = false): String {
        created = Created(id, input, inUse)
        progress = RegistrationProgress(createdId = id)
        return id
    }

    /**
     * Returns also when the purifier is gone, because the answer to an earlier deletion can be lost, and when it stays
     * because another phone connected a sensor. An earlier start of the wizard can have made a claim too, but that is
     * unknown here, so the sensor counts as another phone's.
     */
    private suspend fun deleteUnlessInUse(id: String) {
        try {
            api.deletePurifier(id, ifNoSensor = id !in claimed)
        } catch (e: ApiException.Status) {
            if (e.code != NOT_FOUND && e.reason != PURIFIER_HAS_SENSOR) throw e
        }
    }

    suspend fun createClaim(purifierId: String): CreateClaimResponse =
        api.createClaim(purifierId).also { claimed += purifierId }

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

private fun PurifierSetupInput.toRequest(key: String) = CreatePurifierRequest(
    managementType = managementType.toApi(),
    nickname = nickname?.trim()?.takeIf { it.isNotEmpty() },
    modelCode = modelCode,
    prvPressureCkgfCm2 = pressureKgf?.let(::prvPressureCkgf),
    installedOn = installedOn,
    filters = filters?.map { it.toApi() },
    registrationKey = key,
)

private fun PurifierSetupFilter.toApi() = FilterInput(
    stage = stage,
    name = name,
    filterType = type.toApi(),
    cycleMonths = cycleMonths,
    ratedCapacityMl = ratedCapacityL?.let { liters -> (liters * 1_000).roundToLong() },
)

/**
 * Whether an update is enough to give this purifier the answers of [input]; see [PurifierSetup.save]. What the server
 * filled in is no difference: the filters of a catalog model, and the start day, which stays null when none was sent.
 * Another code of the same catalog model is no difference either.
 */
private fun PurifierResponse.canBecome(input: PurifierSetupInput): Boolean {
    val sameModel = modelCode == input.modelCode || (input.catalog != null && catalogModelId == input.catalog.id)
    val wanted = input.filters ?: input.catalog?.filtersFor(input.managementType)
        ?.map { PurifierSetupFilter(it.stage, it.name, it.filterType, it.ratedCapacityL, it.cycleMonths) }
    val current = filters.map { FilterInput(it.stage, it.name, it.filterType, it.cycleMonths, it.ratedCapacityMl) }
    return sameModel && current == wanted?.map { it.toApi() } && installedOn == input.installedOn &&
        (input.filters != null || managementType == input.managementType.toApi())
}

/** An empty pressure is no difference; an update leaves it out. */
private fun PurifierResponse.needsUpdate(input: PurifierSetupInput): Boolean =
    managementType != input.managementType.toApi() ||
        (input.pressureKgf != null && prvPressureCkgfCm2 != prvPressureCkgf(input.pressureKgf))
