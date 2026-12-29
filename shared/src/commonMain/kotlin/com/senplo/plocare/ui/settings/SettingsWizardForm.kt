package com.senplo.plocare.ui.settings

import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.MakerGroup
import com.senplo.plocare.domain.filter.ManagementType
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.PurifierModelCatalogEntry
import com.senplo.plocare.domain.filter.findModelByCode
import com.senplo.plocare.navigation.NEW_PURIFIER_ID
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.PurifierSetupFilter
import com.senplo.plocare.network.PurifierSetupInput
import com.senplo.plocare.network.SensorRegistrationException
import com.senplo.plocare.network.serverFailureMessage
import com.senplo.plocare.scanner.ScanFrame
import com.senplo.plocare.scanner.parseWifiQr
import com.senplo.plocare.sensor.BluetoothUnavailableException
import com.senplo.plocare.sensor.CalibrationLostException
import com.senplo.plocare.sensor.SensorBusyException
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorNotFoundException
import com.senplo.plocare.sensor.SensorProtocol
import com.senplo.plocare.sensor.SensorSessionException
import com.senplo.plocare.sensor.UnsupportedCommandException
import com.senplo.plocare.sensor.UnsupportedSensorException
import com.senplo.plocare.sensor.WifiFailure
import com.senplo.plocare.sensor.WifiSetupException
import com.senplo.plocare.sensor.isValidModelCode
import com.senplo.plocare.sensor.parseSensorLabel
import com.senplo.plocare.ui.consumer.filtercare.replacementDayLabel
import com.senplo.plocare.ui.consumer.DeviceLoadState
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

/** Figma 4-step wizard (user decision 2026-11-19): 79:2246 → 79:3086 → 79:3305 / 94:4155 → 94:4460. */
internal enum class SettingsStep(val title: String) {
    PURIFIER("정수기 설정"),
    SENSOR("센서 연결"),
    MODEL("정수기 연결"),
    NETWORK("통신 연결"),
}

internal data class ModelFilterTag(
    val stage: Int,
    val name: String,
    val type: FilterType,
    /** Null when unknown. */
    val ratedCapacityL: Double? = null,
    val cycleMonths: Int? = null,
) {
    val label: String get() = "${stage}단 $name"
}

internal data class PurifierModelChoice(
    /** Null when the user entered a model that is not in the catalog. */
    val makerGroup: MakerGroup?,
    val makerName: String,
    val modelName: String,
    val filters: List<ModelFilterTag>,
    val modelCode: String = modelName,
    /** The catalog model; the server then fills the filters. */
    val catalog: PurifierModelCatalogEntry? = null,
)

/** [code] is the code of [entry] on the label or in the list: its model code or a variant code. */
internal fun catalogModelChoice(entry: PurifierModelCatalogEntry, code: String = entry.modelCode) = PurifierModelChoice(
    makerGroup = entry.makerGroup,
    makerName = entry.makerName,
    modelName = entry.modelName,
    filters = entry.presets.firstOrNull()?.filters.orEmpty().map { ModelFilterTag(it.stage, it.name, it.filterType) },
    modelCode = code,
    catalog = entry,
)

/** Filter kinds of a model the user enters, in the order water usually flows through them. */
internal val directFilterTypes: List<FilterType> = listOf(
    FilterType.SEDIMENT,
    FilterType.PRE_CARBON,
    FilterType.MEMBRANE,
    FilterType.POST_CARBON,
    FilterType.COMPOSITE,
    FilterType.UNSPECIFIED,
)

/** Cycle choices of a model the user enters; null is an unknown cycle. */
internal val directCycleOptions: List<Int?> = listOf(null, 4, 6, 8, 12, 18, 24)

internal fun cycleLabel(months: Int?): String = months?.let { "${it}개월" } ?: "주기 모름"

/** A model that is not in the catalog. [cycles] holds the chosen filter kinds; null until the input is usable. */
internal fun directModelRequest(code: String, cycles: Map<FilterType, Int?>): SensorRequest.Model? {
    val modelCode = code.trim()
    if (!isValidModelCode(modelCode) || cycles.isEmpty()) return null
    val filters = directFilterTypes.filter { it in cycles }.mapIndexed { index, type ->
        ModelFilterTag(index + 1, type.label, type, cycleMonths = cycles[type])
    }
    return SensorRequest.Model(modelCode, PurifierModelChoice(null, "", modelCode, filters), scanned = false)
}

/**
 * Figma 94:4155 sample model, used without a server (Web demo and Partner): manual selection and any scanned
 * model code resolve to it. The capacities are the sample purifier's (`DashboardFixtures.kitchenPurifier`), not
 * maker data.
 */
internal val sampleModelChoice = PurifierModelChoice(
    makerGroup = MakerGroup.MAJOR,
    makerName = "제조사 A",
    modelName = "A-IN900",
    filters = listOf(
        ModelFilterTag(1, "세디먼트", FilterType.SEDIMENT, ratedCapacityL = 1_500.0),
        ModelFilterTag(2, "프리카본", FilterType.PRE_CARBON, ratedCapacityL = 1_800.0),
        ModelFilterTag(3, "포스트카본", FilterType.POST_CARBON, ratedCapacityL = 4_000.0),
        ModelFilterTag(4, "UF 멤브레인", FilterType.MEMBRANE, ratedCapacityL = 3_600.0),
    ),
)

/**
 * Options of the in-house pressure sheet (draft `523:1858`, 2026-12-12). [UNKNOWN] sets the default 2.0 kgf/cm².
 * The Consumer wizard registers it with the server; it never goes over BLE (BLE command extension §3.5).
 */
internal enum class PressureOption(val kgf: Double, val label: String, val caption: String? = null) {
    KGF_1_5(1.5, "1.5 kgf/cm²"),
    KGF_2_0(2.0, "2.0 kgf/cm²"),
    KGF_2_5(2.5, "2.5 kgf/cm²"),
    KGF_3_0(3.0, "3.0 kgf/cm²"),
    UNKNOWN(2.0, "잘 모르겠어요", caption = "기본값 2.0 kgf/cm²로 설정해요"),
    ;

    /** Step-1 select box value. */
    val summary: String get() = if (this == UNKNOWN) "기본값 2.0 kgf/cm²" else label
}

/** Management type options; the server needs one because replacement cycles depend on it (user decision 2026-12-16). */
internal val managementOptions: List<ManagementType> = listOf(
    ManagementType.SELF,
    ManagementType.VISIT_2M,
    ManagementType.VISIT_4M,
    ManagementType.VISIT,
)

internal fun managementLabel(type: ManagementType): String = when (type) {
    ManagementType.SELF -> "자가관리"
    ManagementType.VISIT_2M -> "방문관리 • 2개월마다"
    ManagementType.VISIT_4M -> "방문관리 • 4개월마다"
    ManagementType.VISIT -> "방문관리 • 주기를 몰라요"
}

/** Answer to when the filters of a new purifier were last replaced; only a known day differs from today. */
internal sealed interface LastReplacement {
    data object NewPurifier : LastReplacement

    data class On(val date: LocalDate) : LastReplacement

    data object Unknown : LastReplacement
}

/** Filter cycles end after 24 months at most, so an older day changes nothing. */
internal fun lastReplacementRange(today: LocalDate): ClosedRange<LocalDate> = today.minus(3, DateTimeUnit.YEAR)..today

internal fun lastReplacementLabel(answer: LastReplacement, today: LocalDate): String = when (answer) {
    LastReplacement.NewPurifier -> "새 정수기 • 오늘부터 계산"
    is LastReplacement.On -> replacementDayLabel(answer.date, today)
    LastReplacement.Unknown -> "잘 모름 • 오늘부터 계산"
}

internal data class SettingsDraft(
    val step: SettingsStep = SettingsStep.PURIFIER,
    /** Chosen in the pressure sheet; null until the user picks one. */
    val pressure: PressureOption? = null,
    /** BLE name from the sensor label, set once the sensor accepted a session. */
    val sensorCode: String? = null,
    /** Label PoP, kept in memory only so later steps can reconnect. */
    val sensorPop: String? = null,
    val scannedModelCode: String? = null,
    val model: PurifierModelChoice? = null,
    val wifiSsid: String = "",
    val wifiPassword: String = "",
    val management: ManagementType? = null,
    /** True when finishing the wizard registers the purifier and its sensor with the server. */
    val serverSetup: Boolean = false,
    /** Model code of a purifier the server already has; its model cannot change. */
    val fixedModelCode: String? = null,
    /** Model code chosen before the wizard opened. */
    val requestedModelCode: String? = null,
    /** The model known before step 3; the wizard sends it to the sensor without asking again. */
    val plannedModel: SensorRequest.Model? = null,
    /** The purifier as the server has it; null for a new one. */
    val purifier: PurifierDevice? = null,
    /** The server confirmed the sensor of this purifier. */
    val registered: Boolean = false,
    /** Optional; the filters start today without an answer. */
    val lastReplacement: LastReplacement? = null,
) {
    // Keep the label PoP and the Wi-Fi password out of logs.
    override fun toString(): String = "SettingsDraft(step=$step)"
}

/** A registered purifier has its own filter dates, which replacement records change. */
internal val SettingsDraft.asksLastReplacement: Boolean get() = serverSetup && purifier == null

internal val SettingsDraft.knownModel: PurifierModelChoice? get() = model ?: plannedModel?.choice

/**
 * The server needs a management type because replacement cycles depend on it. The question waits for the model:
 * a catalog model with one schedule for every type needs no answer.
 */
internal fun SettingsDraft.asksManagement(): Boolean {
    val model = knownModel ?: return false
    return serverSetup && (model.catalog == null || model.catalog.managementTypes.isNotEmpty())
}

/** Answers the management type itself where the catalog leaves at most one sensible answer. */
private fun SettingsDraft.settleManagement(): SettingsDraft {
    if (!serverSetup || management != null) return this
    val types = knownModel?.catalog?.managementTypes ?: return this
    return when (types.size) {
        0 -> copy(management = ManagementType.SELF)
        1 -> copy(management = types.single())
        else -> this
    }
}

/**
 * Looks up the model that is known before step 3: the one of a registered purifier, or the one chosen when the
 * purifier was added.
 */
internal fun SettingsDraft.withCatalog(models: List<PurifierModelCatalogEntry>): SettingsDraft {
    val match = findModelByCode(models, fixedModelCode ?: requestedModelCode ?: return this) ?: return this
    val choice = catalogModelChoice(match.model, fixedModelCode ?: match.code)
    return copy(
        model = if (model != null && model.modelCode == choice.modelCode) choice else model,
        plannedModel = SensorRequest.Model(choice.modelCode, choice, scanned = false),
    ).settleManagement()
}

/**
 * Each scan step needs the sensor to accept its value before moving on. With a server the management type has to
 * be known once the model is, and the last step also needs the confirmed registration.
 */
internal fun SettingsDraft.canAdvance(): Boolean = when (step) {
    SettingsStep.PURIFIER -> !asksManagement() || management != null
    SettingsStep.SENSOR -> sensorCode != null
    SettingsStep.MODEL -> model != null && (!asksManagement() || management != null)
    SettingsStep.NETWORK -> wifiSsid.isNotBlank() && (!serverSetup || registered)
}

internal enum class ScanTarget(val frame: ScanFrame) {
    SENSOR(ScanFrame.QR),
    MODEL(ScanFrame.BARCODE),
    WIFI(ScanFrame.QR),
}

internal fun SettingsStep.scanTarget(): ScanTarget? = when (this) {
    SettingsStep.PURIFIER -> null
    SettingsStep.SENSOR -> ScanTarget.SENSOR
    SettingsStep.MODEL -> ScanTarget.MODEL
    SettingsStep.NETWORK -> ScanTarget.WIFI
}

/** A value a scan step sends to the sensor over BLE. */
internal sealed interface SensorRequest {
    val step: SettingsStep

    data class Connect(val label: SensorLabel) : SensorRequest {
        override val step get() = SettingsStep.SENSOR
    }

    /** [code] goes to `senplo-model`; [scanned] is false for the manual model screen. */
    data class Model(val code: String, val choice: PurifierModelChoice, val scanned: Boolean) : SensorRequest {
        override val step get() = SettingsStep.MODEL
    }

    data class Wifi(val ssid: String, val password: String) : SensorRequest {
        override val step get() = SettingsStep.NETWORK
    }

    /** Binds the sensor to the purifier on the server, after the sensor joined Wi-Fi. */
    data object Register : SensorRequest {
        override val step get() = SettingsStep.NETWORK
    }
}

/** Without a catalog any valid model code resolves to the sample model. */
private fun sampleModelScan(code: String): SensorRequest.Model = SensorRequest.Model(code, sampleModelChoice, scanned = true)

/**
 * The catalog model of a scanned [code], or the model of this purifier when its own unlisted code is scanned
 * again; null when the code is not in the catalog.
 */
internal fun SettingsDraft.catalogModelScan(models: List<PurifierModelCatalogEntry>, code: String): SensorRequest.Model? {
    plannedModel?.let { if (it.code == code) return it }
    return findModelByCode(models, code)?.let { SensorRequest.Model(it.code, catalogModelChoice(it.model, it.code), scanned = true) }
}

/** Reads scanned text for [target]; null when the text is unusable. */
internal fun parseScan(
    target: ScanTarget,
    raw: String,
    modelScan: (String) -> SensorRequest.Model? = ::sampleModelScan,
): SensorRequest? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return when (target) {
        ScanTarget.SENSOR -> parseSensorLabel(text)?.let { SensorRequest.Connect(it) }
        ScanTarget.MODEL -> text.takeIf(::isValidModelCode)?.let(modelScan)
        ScanTarget.WIFI -> parseWifiQr(text)?.let { SensorRequest.Wifi(it.ssid, it.password) }
    }
}

/** The first of [codes] (nearest the preview centre first) usable for [target]; other codes in view are skipped. */
internal fun parseFirstScan(
    target: ScanTarget,
    codes: List<String>,
    modelScan: (String) -> SensorRequest.Model? = ::sampleModelScan,
): SensorRequest? = codes.firstNotNullOfOrNull { parseScan(target, it, modelScan) }

/** The label PoP is 8 lowercase hex characters (`technical/ble-sensor-contract`); typed codes are lower-cased. */
internal fun normalizePop(text: String): String = text.trim().lowercase()

internal fun isValidPop(pop: String): Boolean = pop.length == 8 && pop.all { it in '0'..'9' || it in 'a'..'f' }

/** Connect request from the nearby sensor sheet (draft `523:1897`): the listed name plus the typed label code. */
internal fun nearbyConnectRequest(name: String, typedPop: String): SensorRequest.Connect? {
    val pop = normalizePop(typedPop)
    if (!name.startsWith(SensorProtocol.NAME_PREFIX) || !isValidPop(pop)) return null
    return SensorRequest.Connect(SensorLabel(name, pop))
}

/** Signal caption of a nearby sensor row (draft `523:1897`). */
internal fun signalCaption(rssi: Int): String = when {
    rssi >= -60 -> "신호 강함 • 가까이 있어요"
    rssi >= -75 -> "신호 보통"
    else -> "신호 약함 • 멀리 있어요"
}

/**
 * Wi-Fi request from the manual entry sheet (draft `522:1905`). The name is sent as typed; an empty password
 * is allowed for open networks.
 */
internal fun manualWifiRequest(ssid: String, password: String): SensorRequest.Wifi? =
    if (ssid.isBlank()) null else SensorRequest.Wifi(ssid, password)

/** Manual model selection stores the model code on the sensor. */
internal fun manualModelRequest(choice: PurifierModelChoice = sampleModelChoice): SensorRequest.Model =
    SensorRequest.Model(choice.modelCode, choice, scanned = false)

internal fun SettingsDraft.sensorLabel(): SensorLabel? {
    val name = sensorCode ?: return null
    val pop = sensorPop ?: return null
    return SensorLabel(name, pop)
}

/** True when the sensor already holds [request], so a repeated camera read needs no BLE call. */
internal fun SettingsDraft.hasAccepted(request: SensorRequest): Boolean = when (request) {
    is SensorRequest.Connect -> sensorLabel() == request.label
    is SensorRequest.Model -> model == request.choice && scannedModelCode == request.code.takeIf { request.scanned }
    is SensorRequest.Wifi -> wifiSsid == request.ssid && wifiPassword == request.password
    SensorRequest.Register -> registered
}

/** The server cannot change the model of a registered purifier (user decision 2026-12-19). */
internal fun SettingsDraft.isOtherModel(request: SensorRequest): Boolean =
    request is SensorRequest.Model && fixedModelCode != null && request.code != fixedModelCode &&
        // The label may show another code of the same model.
        (request.choice.catalog == null || request.choice.catalog.id != plannedModel?.choice?.catalog?.id)

/** Records a value the sensor accepted. */
internal fun SettingsDraft.accept(request: SensorRequest): SettingsDraft = when (request) {
    // A different sensor has none of the earlier model or Wi-Fi values.
    is SensorRequest.Connect -> if (sensorCode == request.label.name) {
        copy(sensorPop = request.label.pop)
    } else {
        copy(
            sensorCode = request.label.name,
            sensorPop = request.label.pop,
            registered = false,
            scannedModelCode = null,
            model = null,
            wifiSsid = "",
            wifiPassword = "",
        )
    }
    is SensorRequest.Model -> copy(
        scannedModelCode = request.code.takeIf { request.scanned },
        // The catalog can arrive while the sensor stores the model of a registered purifier.
        model = plannedModel?.choice?.takeIf {
            fixedModelCode != null && request.choice.catalog == null && it.modelCode == request.choice.modelCode
        } ?: request.choice,
        // An answer the wizard gave itself belongs to the earlier model.
        management = management.takeIf { !serverSetup || fixedModelCode != null || asksManagement() },
    ).settleManagement()
    is SensorRequest.Wifi -> copy(wifiSsid = request.ssid, wifiPassword = request.password, registered = false)
    SensorRequest.Register -> copy(registered = true)
}

/**
 * Records a request the sensor did not accept. A failed Wi-Fi setup leaves the sensor without the earlier
 * network (it took the new credentials and was reset), so the earlier values no longer count as accepted.
 * A failed connect to another sensor leaves none connected (the search closed the earlier link), so the
 * earlier sensor and its values no longer count either.
 */
internal fun SettingsDraft.reject(request: SensorRequest): SettingsDraft = when (request) {
    is SensorRequest.Wifi -> copy(wifiSsid = "", wifiPassword = "", registered = false)
    SensorRequest.Register -> copy(registered = false)
    is SensorRequest.Connect -> if (sensorCode == null || sensorCode == request.label.name) {
        this
    } else {
        copy(
            sensorCode = null,
            sensorPop = null,
            registered = false,
            scannedModelCode = null,
            model = null,
            wifiSsid = "",
            wifiPassword = "",
        )
    }
    is SensorRequest.Model -> this
}

internal fun SensorRequest.workingMessage(): String = when (this) {
    is SensorRequest.Connect -> "센서와 연결하고 있어요"
    is SensorRequest.Model -> "센서에 모델을 저장하고 있어요"
    is SensorRequest.Wifi -> "센서가 ${ssid}에 연결하고 있어요 (최대 40초)"
    SensorRequest.Register -> "센서를 서버에 등록하고 있어요 (최대 1분)"
}

/** Korean message for a failed sensor request. */
internal fun Throwable.sensorFailureMessage(): String = when (this) {
    is BluetoothUnavailableException -> "블루투스가 꺼져 있어요. 블루투스를 켠 뒤 다시 시도해 주세요."
    is SensorNotFoundException -> "센서를 찾지 못했어요. 센서 전원을 확인하고 휴대폰을 가까이 대 주세요."
    is SensorSessionException -> "센서 인증에 실패했어요. 이 센서의 라벨 QR이 맞는지 확인해 주세요."
    is UnsupportedSensorException -> "지원하지 않는 센서 펌웨어예요."
    is UnsupportedCommandException -> "이 센서의 펌웨어는 아직 이 기능을 지원하지 않아요. 센서가 업데이트되면 쓸 수 있어요."
    is SensorBusyException -> "센서가 기준을 다시 잡고 있어요. 1분 뒤에 다시 시도해 주세요."
    is CalibrationLostException -> "시작한 지 5분이 지나서 보정이 취소됐어요. 처음부터 다시 해 주세요."
    is WifiSetupException -> when (reason) {
        WifiFailure.AUTH -> "Wi-Fi 비밀번호가 맞지 않아요. 공유기 QR을 다시 확인해 주세요."
        WifiFailure.NOT_FOUND -> "센서가 Wi-Fi를 찾지 못했어요. 2.4GHz Wi-Fi인지, 공유기가 가까운지 확인해 주세요."
        WifiFailure.TIMEOUT, WifiFailure.OTHER -> "센서가 Wi-Fi에 연결하지 못했어요. 다시 시도해 주세요."
    }
    is SensorRegistrationException ->
        "센서가 서버에 등록되지 않았어요. 센서의 Wi-Fi가 인터넷에 연결되는지 확인한 뒤 다시 시도해 주세요."
    is ApiException -> serverFailureMessage()
    else -> "센서와 통신하지 못했어요. 다시 시도해 주세요."
}

internal const val MODEL_REJECTED_MESSAGE = "센서가 모델 코드를 받지 않았어요."
internal const val OTHER_MODEL_MESSAGE =
    "등록한 정수기와 다른 모델이에요. 모델은 바꿀 수 없으니 새 정수기로 추가해 주세요."
internal const val BLE_UNSUPPORTED_MESSAGE = "이 기기에서는 블루투스로 센서와 연결할 수 없어요."
internal const val BLE_PERMISSION_MESSAGE = "센서와 연결하려면 블루투스 권한을 허용해 주세요."
internal const val SENSOR_FIRST_MESSAGE = "먼저 2단계에서 센서를 연결해 주세요."

internal fun SettingsDraft.advance(): SettingsDraft {
    val next = SettingsStep.entries.getOrNull(step.ordinal + 1) ?: return this
    return copy(step = next)
}

internal fun SettingsDraft.back(): SettingsDraft {
    val previous = SettingsStep.entries.getOrNull(step.ordinal - 1) ?: return this
    return copy(step = previous)
}

internal const val UNKNOWN_VALUE = "알 수 없음"

/** Step-1 summary rows (79:2246): label to value, `알 수 없음` until a model is known. */
internal fun SettingsDraft.modelSummaryRows(): List<Pair<String, String>> {
    val model = knownModel
    return listOfNotNull(
        "제조사 구분" to (model?.makerGroup?.label ?: UNKNOWN_VALUE),
        "제조사" to (model?.makerName?.ifBlank { null } ?: UNKNOWN_VALUE),
        "모델명" to (model?.modelName ?: UNKNOWN_VALUE),
        // Several models share a name.
        model?.modelCode?.takeIf { it != model.modelName }?.let { "모델 코드" to it },
        "필터 구성" to (model?.let { "${it.filters.size}개" } ?: UNKNOWN_VALUE),
    )
}

internal fun PurifierModelChoice.recognizedHeadline(): String = when {
    makerName.isBlank() -> "$modelName 모델로 설정했어요"
    modelCode == modelName -> "$makerName• $modelName 으로 인식했어요"
    else -> "$makerName• $modelName ($modelCode)로 인식했어요"
}

internal fun PurifierModelChoice.filterCountLine(): String = "필터 ${filters.size}개 구성이 자동으로 들어갑니다"

/** The maker can publish one schedule for every visit type; the interval then needs no remark. */
internal fun PurifierModelChoice?.typeLabel(type: ManagementType): String =
    if (type == ManagementType.VISIT && type in this?.catalog?.managementTypes.orEmpty()) "방문관리" else managementLabel(type)

/** What a management type means for the replacement schedule of a catalog model; null when the catalog does not say. */
internal fun PurifierModelChoice.managementCaption(type: ManagementType): String? {
    val types = catalog?.managementTypes?.takeIf { it.isNotEmpty() } ?: return null
    return if (type in types) "제조사가 정한 교체 주기를 써요" else "제조사가 정한 교체 주기가 없어요"
}

/** The types with a maker schedule come first; every type stays available. */
internal fun PurifierModelChoice?.sortedManagementOptions(): List<ManagementType> =
    managementOptions.sortedBy { it !in this?.catalog?.managementTypes.orEmpty() }

/**
 * The wizard is complete once the sensor, model, and Wi-Fi are all set, or for the server once it confirmed
 * the sensor; pressure is optional.
 */
internal fun SettingsDraft.isComplete(): Boolean = model != null &&
    if (serverSetup) registered else sensorCode != null && wifiSsid.isNotBlank()

/**
 * Starting values for a purifier the server has; null [purifier] starts a new one, with [modelCode] when its model
 * was already chosen. [withCatalog] adds what the catalog knows.
 */
internal fun serverSettingsDraft(purifier: PurifierDevice?, modelCode: String = ""): SettingsDraft {
    val draft = SettingsDraft(serverSetup = true, requestedModelCode = modelCode.ifBlank { null })
    if (purifier == null) return draft
    val model = purifier.modelCode.ifBlank { null }?.let { code ->
        PurifierModelChoice(
            makerGroup = null,
            makerName = "",
            modelName = code,
            filters = purifier.filters.map {
                ModelFilterTag(
                    it.stage, it.name, it.filterType, it.ratedCapacityL.takeIf { liters -> liters > 0.0 }, it.cycleMonths,
                )
            },
        )
    }
    return draft.copy(
        pressure = PressureOption.entries.firstOrNull { it.kgf == purifier.prvPressureKgf },
        management = purifier.managementType,
        fixedModelCode = model?.modelCode,
        purifier = purifier,
        model = model,
        plannedModel = model?.takeIf { isValidModelCode(it.modelCode) }?.let(::manualModelRequest),
        registered = purifier.hasRegisteredSensor,
    )
}

/**
 * Adds the registered [purifier] when its list arrives after the wizard opened. Answers the user gave and a sensor
 * connected meanwhile stay; that sensor has no model or registration yet, as after [accept].
 */
internal fun SettingsDraft.withPurifier(purifier: PurifierDevice): SettingsDraft {
    if (!serverSetup || this.purifier != null) return this
    val known = serverSettingsDraft(purifier)
    return copy(
        pressure = pressure ?: known.pressure,
        management = management ?: known.management,
        fixedModelCode = known.fixedModelCode,
        purifier = purifier,
        model = if (sensorCode == null) known.model else model,
        plannedModel = known.plannedModel,
        registered = if (sensorCode == null) known.registered else registered,
    )
}

/**
 * The registered purifier [deviceId] is not known yet. Without its model the wizard would take any other model, so
 * the sensor steps wait for it. An [arrived] purifier counts once [withPurifier] added it.
 */
internal fun SettingsDraft.awaitsPurifier(deviceId: String, arrived: PurifierDevice?, load: DeviceLoadState): Boolean =
    serverSetup && purifier == null && deviceId != NEW_PURIFIER_ID && (arrived != null || load != DeviceLoadState.Ready)

/**
 * Cycles that follow a changed management type of a registered purifier; the server leaves the cycles to the app.
 * Empty when the type stays or the catalog does not know the model.
 */
private fun SettingsDraft.newCycles(type: ManagementType): Map<String, Int?> {
    val catalog = model?.catalog ?: return emptyMap()
    if (purifier == null || purifier.managementType == type) return emptyMap()
    val byStage = catalog.filtersFor(type).associateBy { it.stage }
    return purifier.filters.mapNotNull { filter -> byStage[filter.stage]?.let { filter.id to it.cycleMonths } }.toMap()
}

/** What the server registers; null until the model and the management type are set. */
internal fun SettingsDraft.setupInput(nickname: String): PurifierSetupInput? {
    val model = model ?: return null
    val type = management ?: return null
    return PurifierSetupInput(
        nickname = nickname.ifBlank { null },
        modelCode = scannedModelCode ?: model.modelCode,
        managementType = type,
        pressureKgf = pressure?.kgf,
        filters = if (model.catalog != null) {
            null
        } else {
            model.filters.map { PurifierSetupFilter(it.stage, it.name, it.type, it.ratedCapacityL, it.cycleMonths) }
        },
        newCycles = newCycles(type),
        installedOn = (lastReplacement as? LastReplacement.On)?.date?.takeIf { asksLastReplacement },
        catalog = model.catalog,
    )
}

/**
 * Wizard results kept in memory per settings target. Without a server they fill step 1 when the wizard opens
 * again; the flow test screen reads them in both cases.
 */
internal object CompletedSettingsStore {
    private val drafts = mutableMapOf<String, SettingsDraft>()

    fun get(key: String): SettingsDraft? = drafts[key]

    fun save(key: String, draft: SettingsDraft) {
        drafts[key] = draft.copy(step = SettingsStep.PURIFIER)
    }

    fun clear() = drafts.clear()
}
