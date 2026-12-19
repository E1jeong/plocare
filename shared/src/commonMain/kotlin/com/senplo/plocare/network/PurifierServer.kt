package com.senplo.plocare.network

import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.PurifierModelCatalogEntry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.datetime.LocalDate

/** The signed-in user's purifiers on the server, as the domain model the Consumer screens use. */
class PurifierServer(private val api: PloCareApi) {
    /** Every purifier with its usage and replacement history, newest first. */
    suspend fun load(): List<PurifierDevice> = coroutineScope {
        api.purifiers().map { purifier ->
            async {
                val usage = async { api.usage(purifier.id) }
                val replacements = async { api.replacements(purifier.id) }
                purifier.toDevice(usage.await(), replacements.await())
            }
        }.awaitAll()
    }

    suspend fun catalog(): List<PurifierModelCatalogEntry> = api.catalogModels().map { it.toDomain() }

    suspend fun remove(purifierId: String) = api.deletePurifier(purifierId)

    suspend fun rename(purifierId: String, nickname: String) {
        api.updatePurifier(purifierId, UpdatePurifierRequest(nickname = nickname))
    }

    /** [replacedOn] is null for today. */
    suspend fun replaceFilters(purifierId: String, filterIds: List<String>, replacedOn: LocalDate? = null) {
        api.replaceFilters(purifierId, CreateReplacementRequest(filterIds, replacedOn))
    }

    suspend fun undoReplacement(purifierId: String, replacementId: String) = api.undoReplacement(purifierId, replacementId)
}
