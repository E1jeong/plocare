package com.senplo.plocare.navigation

import kotlinx.serialization.Serializable

/** [Route.DeviceSettings.deviceId] of a purifier the wizard will register. */
const val NEW_PURIFIER_ID = ""

sealed interface Route {
    @Serializable
    data object Splash : Route

    @Serializable
    data object Login : Route

    @Serializable
    data object PartnerSignup : Route

    @Serializable
    data object ConsumerMain : Route

    @Serializable
    data class VisitRequest(
        val filterIds: String = "",
    ) : Route

    @Serializable
    data class FilterPurchase(
        val filterIds: String = "",
    ) : Route

    @Serializable
    data object ProfileEdit : Route

    @Serializable
    data object ContactAddress : Route

    @Serializable
    data object ReplacementHistory : Route

    /** [document] is a `TermsDocument` name. */
    @Serializable
    data class Terms(
        val document: String,
    ) : Route

    @Serializable
    data object Inquiry : Route

    @Serializable
    data object MyInquiries : Route

    @Serializable
    data object Faq : Route

    @Serializable
    data object PartnerMain : Route

    @Serializable
    data object PartnerProfileEdit : Route

    @Serializable
    data object PartnerCenter : Route

    @Serializable
    data object PartnerSettlement : Route

    @Serializable
    data object StockLog : Route

    @Serializable
    data class CustomerWorkspace(
        val customerId: String,
    ) : Route

    @Serializable
    data class WorkInformation(
        val customerId: String,
    ) : Route

    @Serializable
    data class SensorDiagnostics(
        val customerId: String,
    ) : Route

    /** In-house 1-minute flow test opened from the wizard `테스트` pill; no Figma frame (2026-12-04). */
    @Serializable
    data class FlowTest(
        val audience: String,
        /** The wizard's completed-settings key, so the test shows the configured model. */
        val settingsKey: String,
        val deviceTitle: String,
        /** Purifier whose registered sensor is tested. */
        val purifierId: String = "",
    ) : Route

    @Serializable
    data class DeviceSettings(
        val audience: String,
        val deviceId: String,
        val customerId: String = "",
        val deviceNickname: String = "",
        /** Model chosen before the wizard opened; blank when it is chosen in the wizard. */
        val modelCode: String = "",
    ) : Route {
        val isPartnerContext: Boolean get() = audience == PARTNER_SETTINGS_AUDIENCE

        companion object {
            const val CONSUMER_SETTINGS_AUDIENCE = "USER"
            const val PARTNER_SETTINGS_AUDIENCE = "PARTNER"

            fun consumer(deviceId: String, deviceNickname: String = "", modelCode: String = "") = DeviceSettings(
                audience = CONSUMER_SETTINGS_AUDIENCE,
                deviceId = deviceId,
                deviceNickname = deviceNickname,
                modelCode = modelCode,
            )

            fun partner(customerId: String, deviceId: String, deviceNickname: String = "") = DeviceSettings(
                audience = PARTNER_SETTINGS_AUDIENCE,
                deviceId = deviceId,
                customerId = customerId,
                deviceNickname = deviceNickname,
            )
        }
    }
}

enum class ConsumerTabItem(
    val title: String
) {
    DASHBOARD("대시보드"),
    FILTER_CARE("필터"),
    WATER_REPORT("리포트"),
    MY_PAGE("마이페이지")
}

enum class PartnerTab(
    val title: String
) {
    WORK("업무"),
    VISITS("방문 관리"),
    INVENTORY("재고 관리"),
    MY("마이페이지")
}
