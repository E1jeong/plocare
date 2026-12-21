package com.senplo.plocare.domain.filter

/** One filter stage that the maker publishes for a model. Cycle and capacity are null when the maker gives none. */
data class FilterStagePreset(
    val stage: Int,
    val name: String,
    val filterType: FilterType,
    val cycleMonths: Int?,
    val ratedCapacityL: Double? = null,
)

/** The filters of a model for one [managementType]; null when the maker publishes one set for every type. */
data class ModelPreset(val managementType: ManagementType?, val filters: List<FilterStagePreset>)

/** [modelName] is not unique; [modelCode] tells models apart. A label can also show one of [variantCodes]. */
data class PurifierModelCatalogEntry(
    val id: String,
    val makerGroup: MakerGroup,
    val makerName: String,
    val modelName: String,
    val modelCode: String,
    val variantCodes: List<String>,
    val presets: List<ModelPreset>,
    val filtrationType: FiltrationType = FiltrationType.DIRECT,
) {
    /** Management types with their own filter schedule; empty when one schedule covers every type. */
    val managementTypes: List<ManagementType> get() = presets.mapNotNull { it.managementType }

    /** What the server registers for [managementType]: a type without its own schedule gets filters without cycles. */
    fun filtersFor(managementType: ManagementType?): List<FilterStagePreset> {
        val exact = presets.find { it.managementType == managementType } ?: presets.find { it.managementType == null }
        return exact?.filters ?: presets.firstOrNull()?.filters.orEmpty().map { it.copy(cycleMonths = null) }
    }
}

private fun normalized(text: String): String = text.filter { it.isLetterOrDigit() }.lowercase()

/**
 * Models whose maker, name, or code contains every word of [query]. Letter case, spaces, and hyphens do not
 * matter. The result is sorted by maker, name, and code.
 */
fun searchModels(models: List<PurifierModelCatalogEntry>, query: String): List<PurifierModelCatalogEntry> {
    val words = query.split(' ').map(::normalized).filter { it.isNotEmpty() }
    return models
        .filter { model ->
            val fields = (listOf(model.makerName, model.modelName, model.modelCode) + model.variantCodes).map(::normalized)
            words.all { word -> fields.any { word in it } }
        }
        .sortedWith(compareBy({ it.makerName }, { it.modelName }, { it.modelCode }))
}

/** A catalog model and the code of it that a label shows, as the catalog writes it. */
data class ModelCodeMatch(val model: PurifierModelCatalogEntry, val code: String)

/** The model with [code] as its model or variant code; null when there is none, or when the match is ambiguous. */
fun findModelByCode(models: List<PurifierModelCatalogEntry>, code: String): ModelCodeMatch? {
    val all = models.flatMap { model -> (listOf(model.modelCode) + model.variantCodes).map { ModelCodeMatch(model, it) } }
    return all.find { it.code == code.trim() }
        ?: normalized(code).takeIf { it.isNotEmpty() }
            ?.let { wanted -> all.filter { normalized(it.code) == wanted } }
            ?.takeIf { found -> found.distinctBy { it.model.id }.size == 1 }
            ?.first()
}
