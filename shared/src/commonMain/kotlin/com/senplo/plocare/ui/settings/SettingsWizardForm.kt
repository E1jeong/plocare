package com.senplo.plocare.ui.settings

import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.MakerGroup
import com.senplo.plocare.scanner.ScanFrame
import com.senplo.plocare.scanner.parseWifiQr
import com.senplo.plocare.sensor.BluetoothUnavailableException
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorNotFoundException
import com.senplo.plocare.sensor.SensorProtocol
import com.senplo.plocare.sensor.SensorSessionException
import com.senplo.plocare.sensor.UnsupportedSensorException
import com.senplo.plocare.sensor.WifiFailure
import com.senplo.plocare.sensor.WifiSetupException
import com.senplo.plocare.sensor.isValidModelCode
import com.senplo.plocare.sensor.parseSensorLabel

/** Figma 4-step wizard (user decision 2026-11-19): 79:2246 → 79:3086 → 79:3305 / 94:4155 → 94:4460. */
internal enum class SettingsStep(val title: String) {
    PURIFIER("정수기 설정"),
    SENSOR("센서 연결"),
    MODEL("정수기 연결"),
    NETWORK("통신 연결"),
}

internal data class ModelFilterTag(val stage: Int, val name: String, val type: FilterType) {
    val label: String get() = "${stage}단 $name"
}

internal data class PurifierModelChoice(
    val makerGroup: MakerGroup,
    val makerName: String,
    val modelName: String,
    val filters: List<ModelFilterTag>,
)

/**
 * Figma 94:4155 sample model. There is no model catalog yet, so manual selection and any scanned model
 * code resolve to this sample (user decision 2026-11-20).
 */
internal val sampleModelChoice = PurifierModelChoice(
    makerGroup = MakerGroup.MAJOR,
    makerName = "제조사 A",
    modelName = "A-IN900",
    filters = listOf(
        ModelFilterTag(1, "세디먼트", FilterType.SEDIMENT),
        ModelFilterTag(2, "프리카본", FilterType.PRE_CARBON),
        ModelFilterTag(3, "포스트카본", FilterType.POST_CARBON),
        ModelFilterTag(4, "UF 멤브레인", FilterType.MEMBRANE),
    ),
)

/**
 * Options of the in-house pressure sheet (draft `523:1858`, 2026-12-12). [UNKNOWN] sets the default 2.0 kgf/cm².
 * The value stays in the wizard only until the PRV preset path is decided (BLE command extension draft).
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
)

/** Step 1 has no required input; each scan step needs the sensor to accept its value before moving on. */
internal fun SettingsDraft.canAdvance(): Boolean = when (step) {
    SettingsStep.PURIFIER -> true
    SettingsStep.SENSOR -> sensorCode != null
    SettingsStep.MODEL -> model != null
    SettingsStep.NETWORK -> wifiSsid.isNotBlank()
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
}

/** Reads scanned text for [target]; null when the text is unusable. */
internal fun parseScan(target: ScanTarget, raw: String): SensorRequest? {
    val text = raw.trim()
    if (text.isEmpty()) return null
    return when (target) {
        ScanTarget.SENSOR -> parseSensorLabel(text)?.let { SensorRequest.Connect(it) }
        // No model catalog yet: any valid code resolves to the sample model (user decision 2026-11-20).
        ScanTarget.MODEL -> text.takeIf(::isValidModelCode)?.let { SensorRequest.Model(it, sampleModelChoice, scanned = true) }
        ScanTarget.WIFI -> parseWifiQr(text)?.let { SensorRequest.Wifi(it.ssid, it.password) }
    }
}

/** The first of [codes] (nearest the preview centre first) usable for [target]; other codes in view are skipped. */
internal fun parseFirstScan(target: ScanTarget, codes: List<String>): SensorRequest? =
    codes.firstNotNullOfOrNull { parseScan(target, it) }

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

/** Manual model selection stores the model name on the sensor (user decision 2026-12-05). */
internal fun manualModelRequest(choice: PurifierModelChoice = sampleModelChoice): SensorRequest.Model =
    SensorRequest.Model(choice.modelName, choice, scanned = false)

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
}

/** Records a value the sensor accepted. */
internal fun SettingsDraft.accept(request: SensorRequest): SettingsDraft = when (request) {
    // A different sensor has none of the earlier model or Wi-Fi values.
    is SensorRequest.Connect -> if (sensorCode == request.label.name) {
        copy(sensorPop = request.label.pop)
    } else {
        copy(
            sensorCode = request.label.name,
            sensorPop = request.label.pop,
            scannedModelCode = null,
            model = null,
            wifiSsid = "",
            wifiPassword = "",
        )
    }
    is SensorRequest.Model -> copy(scannedModelCode = request.code.takeIf { request.scanned }, model = request.choice)
    is SensorRequest.Wifi -> copy(wifiSsid = request.ssid, wifiPassword = request.password)
}

/**
 * Records a request the sensor did not accept. A failed Wi-Fi setup leaves the sensor without the earlier
 * network (it took the new credentials and was reset), so the earlier values no longer count as accepted.
 * A failed connect to another sensor leaves none connected (the search closed the earlier link), so the
 * earlier sensor and its values no longer count either.
 */
internal fun SettingsDraft.reject(request: SensorRequest): SettingsDraft = when (request) {
    is SensorRequest.Wifi -> copy(wifiSsid = "", wifiPassword = "")
    is SensorRequest.Connect -> if (sensorCode == null || sensorCode == request.label.name) {
        this
    } else {
        copy(
            sensorCode = null,
            sensorPop = null,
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
}

/** Korean message for a failed sensor request. */
internal fun Throwable.sensorFailureMessage(): String = when (this) {
    is BluetoothUnavailableException -> "블루투스가 꺼져 있어요. 블루투스를 켠 뒤 다시 시도해 주세요."
    is SensorNotFoundException -> "센서를 찾지 못했어요. 센서 전원을 확인하고 휴대폰을 가까이 대 주세요."
    is SensorSessionException -> "센서 인증에 실패했어요. 이 센서의 라벨 QR이 맞는지 확인해 주세요."
    is UnsupportedSensorException -> "지원하지 않는 센서 펌웨어예요."
    is WifiSetupException -> when (reason) {
        WifiFailure.AUTH -> "Wi-Fi 비밀번호가 맞지 않아요. 공유기 QR을 다시 확인해 주세요."
        WifiFailure.NOT_FOUND -> "센서가 Wi-Fi를 찾지 못했어요. 2.4GHz Wi-Fi인지, 공유기가 가까운지 확인해 주세요."
        WifiFailure.TIMEOUT, WifiFailure.OTHER -> "센서가 Wi-Fi에 연결하지 못했어요. 다시 시도해 주세요."
    }
    else -> "센서와 통신하지 못했어요. 다시 시도해 주세요."
}

internal const val MODEL_REJECTED_MESSAGE = "센서가 모델 코드를 받지 않았어요."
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

/** Step-1 summary rows (79:2246): label to value, `알 수 없음` until a model is set. */
internal fun SettingsDraft.modelSummaryRows(): List<Pair<String, String>> {
    val model = model
    return listOf(
        "제조사 구분" to (model?.makerGroup?.label ?: UNKNOWN_VALUE),
        "제조사" to (model?.makerName ?: UNKNOWN_VALUE),
        "모델명" to (model?.modelName ?: UNKNOWN_VALUE),
        "필터 구성" to (model?.let { "${it.filters.size}개" } ?: UNKNOWN_VALUE),
    )
}

internal fun PurifierModelChoice.recognizedHeadline(): String = "$makerName• $modelName 으로 인식했어요"

internal fun PurifierModelChoice.filterCountLine(): String = "필터 ${filters.size}개 구성이 자동으로 들어갑니다"

/** The wizard is complete once the sensor, model, and Wi-Fi are all set; pressure is optional (step 1 needs no input). */
internal fun SettingsDraft.isComplete(): Boolean =
    sensorCode != null && model != null && wifiSsid.isNotBlank()

/**
 * Wizard results kept in memory per settings target until a device backend exists (NV-07). The plan
 * assumes a finished wizard fills the step-1 values, which then enable the `테스트` pill.
 */
internal object CompletedSettingsStore {
    private val drafts = mutableMapOf<String, SettingsDraft>()

    fun get(key: String): SettingsDraft? = drafts[key]

    fun save(key: String, draft: SettingsDraft) {
        drafts[key] = draft.copy(step = SettingsStep.PURIFIER)
    }
}
