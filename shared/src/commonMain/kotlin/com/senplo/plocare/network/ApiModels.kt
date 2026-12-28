package com.senplo.plocare.network

import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Wire types of the `plocare-backend` contract (`openapi.json`). Units are integers as the server sends them:
// mL, UTC seconds, and hundredths of kgf/cm². Null request fields are left out of the JSON.

@Serializable
enum class ApiManagementType {
    @SerialName("self") SELF,
    @SerialName("visit") VISIT,
    @SerialName("visit_2m") VISIT_2M,
    @SerialName("visit_4m") VISIT_4M,
}

@Serializable
enum class ApiFiltrationType {
    @SerialName("direct") DIRECT,
    @SerialName("tank") TANK,
}

@Serializable
enum class ApiFilterType {
    @SerialName("sediment") SEDIMENT,
    @SerialName("pre_carbon") PRE_CARBON,
    @SerialName("post_carbon") POST_CARBON,
    @SerialName("membrane") MEMBRANE,
    @SerialName("composite") COMPOSITE,
    @SerialName("unspecified") UNSPECIFIED,
}

@Serializable
enum class ApiReplacementSource {
    @SerialName("self") SELF,
    @SerialName("partner") PARTNER,
}

@Serializable
enum class ClaimStatus {
    @SerialName("pending") PENDING,
    @SerialName("registered") REGISTERED,
    @SerialName("expired") EXPIRED,
}

@Serializable
data class GoogleLoginRequest(@SerialName("id_token") val idToken: String)

@Serializable
data class LoginResponse(
    @SerialName("session_token") val sessionToken: String,
    @SerialName("expires_at") val expiresAt: Long,
)

@Serializable
enum class ApiMakerGroup {
    @SerialName("major") MAJOR,
    @SerialName("other") OTHER,
}

@Serializable
data class CatalogFilterResponse(
    val stage: Int,
    val name: String,
    @SerialName("filter_type") val filterType: ApiFilterType,
    @SerialName("cycle_months") val cycleMonths: Int?,
    @SerialName("rated_capacity_ml") val ratedCapacityMl: Long?,
)

@Serializable
data class CatalogPresetResponse(
    @SerialName("management_type") val managementType: ApiManagementType?,
    val filters: List<CatalogFilterResponse>,
)

@Serializable
data class CatalogModelResponse(
    val id: String,
    @SerialName("maker_group") val makerGroup: ApiMakerGroup,
    @SerialName("maker_name") val makerName: String,
    @SerialName("model_name") val modelName: String,
    @SerialName("model_code") val modelCode: String,
    @SerialName("variant_codes") val variantCodes: List<String>,
    @SerialName("filtration_type") val filtrationType: ApiFiltrationType,
    val presets: List<CatalogPresetResponse>,
)

@Serializable
data class FilterInput(
    val stage: Int,
    val name: String,
    @SerialName("filter_type") val filterType: ApiFilterType,
    @SerialName("cycle_months") val cycleMonths: Int? = null,
    @SerialName("rated_capacity_ml") val ratedCapacityMl: Long? = null,
)

@Serializable
data class CreatePurifierRequest(
    @SerialName("management_type") val managementType: ApiManagementType,
    val nickname: String? = null,
    @SerialName("model_code") val modelCode: String? = null,
    @SerialName("prv_pressure_ckgf_cm2") val prvPressureCkgfCm2: Int? = null,
    /** The filters start on this day; today when left out. */
    @SerialName("installed_on") val installedOn: LocalDate? = null,
    val filters: List<FilterInput>? = null,
    /** A UUID; a repeat with the same key returns the purifier that is already registered, unchanged. */
    @SerialName("registration_key") val registrationKey: String? = null,
) {
    // Keep the key out of logs.
    override fun toString(): String = "CreatePurifierRequest"
}

@Serializable
data class UpdatePurifierRequest(
    @SerialName("management_type") val managementType: ApiManagementType? = null,
    @SerialName("prv_pressure_ckgf_cm2") val prvPressureCkgfCm2: Int? = null,
    val nickname: String? = null,
    val filters: List<FilterCycleInput>? = null,
)

/** A new cycle of a current filter. [cycleMonths] has no default, so a null is sent and clears the cycle. */
@Serializable
data class FilterCycleInput(val id: String, @SerialName("cycle_months") val cycleMonths: Int?)

@Serializable
data class FilterResponse(
    val id: String,
    val stage: Int,
    val name: String,
    @SerialName("filter_type") val filterType: ApiFilterType,
    @SerialName("cycle_months") val cycleMonths: Int?,
    @SerialName("rated_capacity_ml") val ratedCapacityMl: Long?,
    @SerialName("baseline_ml") val baselineMl: Long,
    @SerialName("installed_on") val installedOn: LocalDate,
)

@Serializable
data class PurifierSensorResponse(val id: String, val mac: String)

@Serializable
data class PurifierResponse(
    val id: String,
    val nickname: String?,
    @SerialName("model_code") val modelCode: String?,
    @SerialName("filtration_type") val filtrationType: ApiFiltrationType?,
    @SerialName("management_type") val managementType: ApiManagementType,
    @SerialName("prv_pressure_ckgf_cm2") val prvPressureCkgfCm2: Int?,
    @SerialName("household_size") val householdSize: Int?,
    @SerialName("installed_on") val installedOn: LocalDate?,
    val filters: List<FilterResponse>,
    val devices: List<PurifierSensorResponse>,
    @SerialName("created_at") val createdAt: Long,
    /** Null for a model that is not in the catalog. */
    @SerialName("catalog_model_id") val catalogModelId: String? = null,
)

@Serializable
data class DailyUsageResponse(val date: LocalDate, @SerialName("vol_ml") val volMl: Long)

/** The app derives the per-filter dates itself from the same formulas, so it reads only the purifier totals. */
@Serializable
data class PurifierUsageResponse(
    @SerialName("total_ml") val totalMl: Long,
    @SerialName("today_ml") val todayMl: Long,
    @SerialName("daily_avg_ml") val dailyAvgMl: Long,
    @SerialName("recent_daily") val recentDaily: List<DailyUsageResponse>,
    @SerialName("last_seen_at") val lastSeenAt: Long?,
    /** Full days without a draw when the server wants the sensor checked; null, or left out by an older server, otherwise. */
    @SerialName("no_draw_days") val noDrawDays: Int? = null,
)

@Serializable
data class ReplacedFilterResponse(
    val stage: Int,
    val name: String,
    @SerialName("filter_type") val filterType: ApiFilterType,
)

@Serializable
data class ReplacementResponse(
    val id: String,
    /** Null when the replacement can no longer be undone. */
    @SerialName("undo_until") val undoUntil: Long?,
    @SerialName("replaced_on") val replacedOn: LocalDate,
    val source: ApiReplacementSource,
    @SerialName("total_ml") val totalMl: Long,
    val filters: List<ReplacedFilterResponse>,
)

@Serializable
data class CreateReplacementRequest(
    @SerialName("filter_ids") val filterIds: List<String>,
    /** Today when left out. */
    @SerialName("replaced_on") val replacedOn: LocalDate? = null,
)

@Serializable
data class ContactConsentInput(
    @SerialName("privacy_version") val privacyVersion: String,
    @SerialName("partner_sharing_version") val partnerSharingVersion: String,
)

@Serializable
data class ContactConsentResponse(
    @SerialName("privacy_version") val privacyVersion: String,
    @SerialName("partner_sharing_version") val partnerSharingVersion: String,
)

/** Every field is null when the user saved no contact. */
@Serializable
data class ContactResponse(
    val name: String?,
    val phone: String?,
    @SerialName("road_address") val roadAddress: String?,
    @SerialName("address_detail") val addressDetail: String?,
    val postcode: String?,
    val note: String?,
    val consent: ContactConsentResponse?,
) {
    override fun toString(): String = "ContactResponse"
}

/** The contact fields have no default, so a null is sent and clears the field. */
@Serializable
data class UpdateContactRequest(
    val name: String?,
    val phone: String?,
    @SerialName("road_address") val roadAddress: String?,
    @SerialName("address_detail") val addressDetail: String?,
    val postcode: String?,
    val note: String?,
    val consent: ContactConsentInput? = null,
) {
    override fun toString(): String = "UpdateContactRequest"
}

@Serializable
enum class ApiInquiryCategory {
    @SerialName("sensor_app") SENSOR_APP,
    @SerialName("filter") FILTER,
    @SerialName("order_delivery") ORDER_DELIVERY,
    @SerialName("visit") VISIT,
    @SerialName("other") OTHER,
}

@Serializable
enum class ApiInquiryStatus {
    @SerialName("received") RECEIVED,
    @SerialName("answered") ANSWERED,
}

@Serializable
data class CreateInquiryRequest(val category: ApiInquiryCategory, val content: String)

@Serializable
data class InquiryResponse(
    val id: String,
    val category: ApiInquiryCategory,
    val content: String,
    val status: ApiInquiryStatus,
    val answer: String?,
    @SerialName("created_at") val createdAt: Long,
)

@Serializable
enum class ApiVisitWindow {
    @SerialName("morning") MORNING,
    @SerialName("afternoon") AFTERNOON,
}

@Serializable
enum class ApiVisitStatus {
    @SerialName("requested") REQUESTED,
    @SerialName("confirmed") CONFIRMED,
    @SerialName("completed") COMPLETED,
    @SerialName("cancelled") CANCELLED,
}

@Serializable
data class ApiVisitPreference(val date: LocalDate, val window: ApiVisitWindow)

@Serializable
data class CreateVisitRequest(
    @SerialName("purifier_id") val purifierId: String,
    @SerialName("filter_ids") val filterIds: List<String>,
    val preferences: List<ApiVisitPreference>,
)

@Serializable
data class VisitResponse(
    val id: String,
    val status: ApiVisitStatus,
    @SerialName("purifier_id") val purifierId: String?,
    @SerialName("purifier_nickname") val purifierNickname: String?,
    val filters: List<ReplacedFilterResponse>,
    val preferences: List<ApiVisitPreference>,
    @SerialName("created_at") val createdAt: Long,
)

/** The code of a `409`, where one route has several reasons. */
@Serializable
data class ConflictResponse(val code: String? = null)

@Serializable
data class CreateClaimRequest(@SerialName("purifier_id") val purifierId: String)

@Serializable
data class CreateClaimResponse(
    @SerialName("claim_id") val claimId: String,
    @SerialName("claim_token") val claimToken: String,
) {
    // The token binds a sensor to the account; keep it out of logs.
    override fun toString(): String = "CreateClaimResponse(claimId=$claimId)"
}

@Serializable
data class ClaimStatusResponse(val status: ClaimStatus)

@Serializable
data class CalibrationRequest(
    @SerialName("ref_ml") val refMl: Int,
    @SerialName("on_ms") val onMs: Long,
    val events: Int,
)

@Serializable
data class CalibrationResponse(@SerialName("kv_ml_min") val kvMlMin: Int)
