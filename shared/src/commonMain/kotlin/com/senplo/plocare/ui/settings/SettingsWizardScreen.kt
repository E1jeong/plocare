package com.senplo.plocare.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.FilterType
import com.senplo.plocare.domain.filter.MakerGroup
import com.senplo.plocare.navigation.Route
import com.senplo.plocare.scanner.CodeScannerView
import com.senplo.plocare.sensor.NearbySensor
import com.senplo.plocare.sensor.SensorCodeStore
import com.senplo.plocare.sensor.SensorSetupSession
import com.senplo.plocare.sensor.isValidModelCode
import com.senplo.plocare.sensor.rememberBluetoothPermission
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.navigation.NEW_PURIFIER_ID
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.CreateClaimResponse
import com.senplo.plocare.network.PurifierSetup
import com.senplo.plocare.network.serverToday
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.scanSensors
import com.senplo.plocare.sensor.sensorBleSupported
import com.senplo.plocare.ui.components.PloCareBottomSheet
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareChip
import com.senplo.plocare.ui.components.PloCareWizardHeader
import com.senplo.plocare.ui.consumer.DeviceLoadState
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_check_thin
import plocare.shared.generated.resources.ic_chevron_down
import plocare.shared.generated.resources.ic_chevron_forward
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Figma 4-step purifier settings (79:2246, 79:3086, 79:3305 / 94:4155, 94:4460). Steps 2–4 send the
 * scanned value to the sensor over BLE and move on only after the sensor accepts it (user decision
 * 2026-12-05). Pressure options, the nearby sensor list, and manual Wi-Fi entry open in-house sheets
 * (in-house drafts 523:1858, 523:1897, 522:1905 in the designer file).
 */
@Composable
fun SettingsWizardScreen(
    context: Route.DeviceSettings,
    onBack: () -> Unit,
    /** Gets the purifier's server ID, or null when the wizard runs without a server. */
    onFinished: (purifierId: String?) -> Unit,
    onOpenFlowTest: (deviceTitle: String) -> Unit = {},
    server: PurifierSetup? = null,
    /** The purifier being set up as the server has it; null for a new one. */
    purifier: PurifierDevice? = null,
    /** Whether [purifier] can still arrive: Android can restore the wizard before the purifier list is loaded. */
    purifierLoad: DeviceLoadState = DeviceLoadState.Ready,
    onRetryPurifier: suspend () -> Unit = {},
    catalog: ModelCatalogStore? = null,
    /** Null without a server or a safe place for the label codes. */
    sensorCodes: SensorCodeStore? = null,
) {
    SettingsWizard(
        context = context,
        onBack = onBack,
        onFinished = onFinished,
        onOpenFlowTest = onOpenFlowTest,
        server = server,
        catalog = catalog,
        sensorCodes = sensorCodes,
        purifier = purifier,
        purifierLoad = purifierLoad,
        onRetryPurifier = onRetryPurifier,
        initialDraft = if (server != null) {
            serverSettingsDraft(purifier, context.modelCode)
        } else {
            CompletedSettingsStore.get(context.settingsKey) ?: SettingsDraft()
        },
    )
}

/** Identifies one settings target (audience, customer, device) for [CompletedSettingsStore]. */
internal val Route.DeviceSettings.settingsKey: String
    get() = "$audience/$customerId/$deviceId"


/** Reads what step 1 waits for again: the purifier and, when it is missing, the catalog. */
internal suspend fun retrySetupData(refreshPurifier: suspend () -> Unit, catalog: ModelCatalogStore?) = coroutineScope {
    launch { catalog?.load() }
    refreshPurifier()
}

/** Starts with [initial] and adds the [purifier] and the models of the [catalog] when they arrive. */
@Composable
internal fun rememberSettingsDraft(
    initial: SettingsDraft,
    purifier: PurifierDevice?,
    catalog: ModelCatalogStore?,
    retryAfter: Duration = 5.seconds,
): MutableState<SettingsDraft> {
    val draft = remember { mutableStateOf(initial) }
    val models = (catalog?.state?.collectAsState()?.value as? ModelCatalogStore.State.Ready)?.models
    if (catalog != null) LaunchedEffect(catalog) { catalog.loadUntilReady(retryAfter) }
    LaunchedEffect(purifier, models) {
        if (purifier != null) draft.value = draft.value.withPurifier(purifier)
        if (models != null) draft.value = draft.value.withCatalog(models)
    }
    return draft
}

/** [initialDraft] and the open flags set the starting state (default: step 1). */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SettingsWizard(
    context: Route.DeviceSettings,
    onBack: () -> Unit,
    onFinished: (purifierId: String?) -> Unit,
    onOpenFlowTest: (deviceTitle: String) -> Unit = {},
    server: PurifierSetup? = null,
    /** Null without a server; every model then resolves to the sample. */
    catalog: ModelCatalogStore? = null,
    sensorCodes: SensorCodeStore? = null,
    purifier: PurifierDevice? = null,
    purifierLoad: DeviceLoadState = DeviceLoadState.Ready,
    onRetryPurifier: suspend () -> Unit = {},
    initialDraft: SettingsDraft = SettingsDraft(),
    initialManualModelOpen: Boolean = false,
    initialScanGuideOpen: Boolean = false,
) {
    val catalogState = catalog?.state?.collectAsState()?.value
    val models = (catalogState as? ModelCatalogStore.State.Ready)?.models
    var draft by rememberSettingsDraft(initialDraft, purifier, catalog)
    var retryingPurifier by remember { mutableStateOf(false) }
    val awaitsPurifier = draft.awaitsPurifier(context.deviceId, purifier, purifierLoad)
    var manualModelOpen by rememberSaveable { mutableStateOf(initialManualModelOpen) }
    var pickedModelId by rememberSaveable { mutableStateOf<String?>(null) }
    // The form for a model that is not in the catalog, opened from the manual selection or an unknown scan.
    var directModelOpen by rememberSaveable { mutableStateOf(false) }
    var directCode by rememberSaveable { mutableStateOf("") }
    var directCycles by remember { mutableStateOf(emptyMap<FilterType, Int?>()) }
    var unknownModelCode by remember { mutableStateOf<String?>(null) }
    var scanGuideOpen by rememberSaveable { mutableStateOf(initialScanGuideOpen) }
    var pressureSheetOpen by rememberSaveable { mutableStateOf(false) }
    var managementSheetOpen by rememberSaveable { mutableStateOf(false) }
    var lastReplacementSheetOpen by rememberSaveable { mutableStateOf(false) }
    var purifierId by remember { mutableStateOf(context.deviceId.takeIf { it != NEW_PURIFIER_ID }) }
    var nearbySheetOpen by rememberSaveable { mutableStateOf(false) }
    var wifiSheetOpen by rememberSaveable { mutableStateOf(false) }
    val setup = remember { SensorSetupSession() }
    DisposableEffect(setup) { onDispose { setup.release() } }
    val bluetooth = rememberBluetoothPermission()
    val scope = rememberCoroutineScope()
    var task by remember { mutableStateOf<SensorTask?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    val identifier = remember(setup) { SensorIdentifier(setup) }
    var identifyJob by remember { mutableStateOf<Job?>(null) }

    /** Saves the purifier and gets a claim before the sensor is touched, so a server problem shows up first. */
    suspend fun PurifierSetup.claim(): CreateClaimResponse {
        val input = checkNotNull(draft.setupInput(context.deviceNickname)) { "Model and management type are set by step 4" }
        // A purifier registered by this wizard run stays "new" so that another model can still replace it.
        val existing = context.deviceId.takeIf { it != NEW_PURIFIER_ID }
        return createClaim(save(existing, input).also { purifierId = it })
    }

    suspend fun PurifierSetup.register(label: SensorLabel, claim: CreateClaimResponse) {
        task = SensorTask.Working(SensorRequest.Register)
        try {
            val id = checkNotNull(purifierId) { "The claim is for a saved purifier" }
            registerSensor(setup, label, claim, id, draft.purifier?.sensors.orEmpty(), sensorCodes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw RegistrationFailure(e)
        }
        draft = draft.accept(SensorRequest.Register)
    }

    fun send(request: SensorRequest) {
        if (task is SensorTask.Working) return
        if (draft.isOtherModel(request)) {
            task = SensorTask.Failed(request, OTHER_MODEL_MESSAGE)
            return
        }
        if (!sensorBleSupported) {
            task = SensorTask.Failed(request, BLE_UNSUPPORTED_MESSAGE)
            return
        }
        val label = (request as? SensorRequest.Connect)?.label ?: draft.sensorLabel()
        if (label == null) {
            task = SensorTask.Failed(request, SENSOR_FIRST_MESSAGE)
            return
        }
        bluetooth.request { granted ->
            if (!granted) {
                task = SensorTask.Failed(request, BLE_PERMISSION_MESSAGE)
                return@request
            }
            task = SensorTask.Working(request)
            // A sensor that does not answer `센서 찾기` must not hold up the setup.
            identifyJob?.cancel()
            identifier.reset()
            job = scope.launch {
                task = try {
                    val accepted = when (request) {
                        is SensorRequest.Connect -> setup.connect(label, draft.purifier, sensorCodes) {
                            if (task == SensorTask.Working(request)) task = SensorTask.Working(request, found = true)
                        }.let { true }
                        is SensorRequest.Model -> setup.writeModel(label, request.code)
                        is SensorRequest.Wifi -> {
                            val claim = server?.claim()
                            setup.provisionWifi(label, request.ssid, request.password, keepOpen = claim != null)
                            draft = draft.accept(request)
                            if (claim != null) server.register(label, claim)
                            true
                        }
                        SensorRequest.Register -> {
                            checkNotNull(server).let { it.register(label, it.claim()) }
                            true
                        }
                    }
                    if (accepted) {
                        // Wi-Fi and registration update the draft as each part succeeds.
                        if (request.step != SettingsStep.NETWORK) draft = draft.accept(request)
                        null
                    } else {
                        SensorTask.Failed(request, MODEL_REJECTED_MESSAGE)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: RegistrationFailure) {
                    // Wi-Fi works, so `다시 시도` repeats only the registration.
                    draft = draft.reject(SensorRequest.Register)
                    SensorTask.Failed(SensorRequest.Register, e.reason.sensorFailureMessage())
                } catch (e: ApiException) {
                    // The server refused before the sensor got the request.
                    SensorTask.Failed(request, e.sensorFailureMessage())
                } catch (e: Exception) {
                    draft = draft.reject(request)
                    SensorTask.Failed(request, e.sensorFailureMessage())
                }
            }
        }
    }

    fun identify() {
        val label = draft.sensorLabel() ?: return
        if (identifyJob?.isActive == true) return
        bluetooth.request { granted ->
            if (!granted) {
                identifier.fail(BLE_PERMISSION_MESSAGE)
                return@request
            }
            identifyJob = scope.launch { identifier.blink(label) }
        }
    }

    fun submit(request: SensorRequest) {
        // Another sensor replaces a running sensor search (WIZ-01); other requests run to the end.
        val running = task as? SensorTask.Working
        if (running != null) {
            if (running.request is SensorRequest.Connect && request is SensorRequest.Connect && running.request != request) {
                job?.cancel()
                task = null
                send(request)
            }
            return
        }
        if (draft.hasAccepted(request)) return
        send(request)
    }

    fun openDirectModel(code: String) {
        directCode = code
        directModelOpen = true
        manualModelOpen = true
    }

    fun onScan(target: ScanTarget, codes: List<String>) {
        if (target == ScanTarget.MODEL && catalog != null) {
            val known = models ?: return
            val request = parseFirstScan(target, codes) { draft.catalogModelScan(known, it) }
            if (request == null) {
                // Other barcodes on the label are no model codes; the user decides with the box below the camera.
                if (task !is SensorTask.Working && draft.model == null) {
                    unknownModelCode = codes.firstOrNull { isValidModelCode(it.trim()) }?.trim() ?: unknownModelCode
                }
                return
            }
            unknownModelCode = null
            if (task !is SensorTask.Working && (task as? SensorTask.Failed)?.request == request) return
            submit(request)
            return
        }
        val request = parseFirstScan(target, codes) ?: return
        // The camera reports the same code repeatedly; after a failure only `다시 시도` resends it.
        if (task !is SensorTask.Working && (task as? SensorTask.Failed)?.request == request) return
        submit(request)
    }

    fun retry(failed: SensorTask.Failed) {
        task = null
        send(failed.request)
    }
    val deviceNickname = remember(context.deviceId, context.deviceNickname) {
        context.deviceNickname.ifBlank {
            when (context.deviceId) {
                DashboardFixtures.KITCHEN_ID -> "우리 집 주방 정수기"
                DashboardFixtures.OFFICE_ID -> "사무실 직수 정수기"
                NEW_PURIFIER_ID -> "새 정수기"
                else -> context.deviceId
            }
        }
    }
    val deviceTitle = if (context.isPartnerContext) "고객 ${context.customerId} · $deviceNickname" else deviceNickname

    // A model that is already known goes to the sensor without another question.
    LaunchedEffect(draft.step, draft.plannedModel) {
        val planned = draft.plannedModel
        if (draft.step == SettingsStep.MODEL && draft.model == null && planned != null && task == null) send(planned)
    }

    fun goBack() {
        when {
            directModelOpen -> {
                directModelOpen = false
                // An unknown scan opens the form directly; without a list behind it, go back to the camera.
                if (unknownModelCode != null) manualModelOpen = false
            }
            manualModelOpen -> manualModelOpen = false
            draft.step == SettingsStep.PURIFIER -> onBack()
            else -> draft = draft.back()
        }
    }

    BackHandler(enabled = manualModelOpen || draft.step != SettingsStep.PURIFIER) { goBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PloCareColor.Background)
            .statusBarsPadding(),
    ) {
        PloCareWizardHeader(
            title = when {
                directModelOpen -> "모델 직접 등록"
                manualModelOpen -> "모델 • 필터 확인"
                else -> draft.step.title
            },
            deviceTitle = deviceTitle,
            currentStep = draft.step.ordinal + 1,
            totalSteps = SettingsStep.entries.size,
            onBackClick = { goBack() },
            // Figma keeps the `테스트` pill on step 1 only. It opens the in-house flow test once the wizard
            // has been finished and its values fill step 1 (user decision 2026-12-04).
            onTestClick = if (draft.step == SettingsStep.PURIFIER && !manualModelOpen) ({
                // The test screen shows the configured model from the store.
                CompletedSettingsStore.save(context.settingsKey, draft)
                onOpenFlowTest(deviceTitle)
            }) else null,
            testEnabled = draft.isComplete(),
        )

        Column(
            modifier = Modifier
                .weight(1f)
                // Each step starts at its top, also after the sensor step scrolled to `센서 찾기`.
                .verticalScroll(key(draft.step) { rememberScrollState() })
                .padding(start = 12.dp, top = 24.dp, end = 12.dp, bottom = 12.dp),
        ) {
            val stepTask = task?.takeIf { it.request.step == draft.step }
            WizardCard {
                when {
                    directModelOpen -> {
                        CardTitle("모델 직접 등록")
                        DirectModelForm(
                            code = directCode,
                            onCodeChange = { directCode = it },
                            cycles = directCycles,
                            onCyclesChange = { directCycles = it },
                        )
                    }
                    manualModelOpen && catalog != null -> {
                        CardTitle("모델 • 필터 확인")
                        ModelPicker(
                            catalog = catalog,
                            selectedId = pickedModelId,
                            onSelect = { pickedModelId = it.id },
                            missingAction = "모델 코드와 필터 직접 입력",
                            onMissing = { openDirectModel(directCode) },
                        )
                    }
                    manualModelOpen -> ManualModelContent()
                    draft.step == SettingsStep.PURIFIER -> PurifierStepContent(
                        draft = draft,
                        loading = when {
                            !awaitsPurifier -> null
                            retryingPurifier -> DeviceLoadState.Loading
                            else -> purifierLoad
                        },
                        onRetry = {
                            if (!retryingPurifier) {
                                retryingPurifier = true
                                scope.launch {
                                    retrySetupData(onRetryPurifier, catalog)
                                    retryingPurifier = false
                                }
                            }
                        },
                        onPressureClick = { pressureSheetOpen = true },
                        onManagementClick = { managementSheetOpen = true },
                        onLastReplacementClick = { lastReplacementSheetOpen = true },
                    )
                    draft.step == SettingsStep.SENSOR -> ScanStepContent(
                        title = "센서 연결",
                        guide = "센서에 붙은 QR 또는 바코드를 비춰 주세요",
                        target = ScanTarget.SENSOR,
                        showToast = true,
                        onCodes = { codes -> onScan(ScanTarget.SENSOR, codes) },
                    ) {
                        when {
                            stepTask is SensorTask.Working -> {
                                val name = (stepTask.request as SensorRequest.Connect).label.name
                                if (stepTask.found) SensorFoundBox(name, badge = "연결중") else SensorWorkingBox("센서 ${name}를 찾고 있어요")
                            }
                            stepTask is SensorTask.Failed -> SensorFailedBox(stepTask.message) { retry(stepTask) }
                            else -> draft.sensorCode?.let {
                                SensorFoundBox(it, badge = "연결됨")
                                IdentifyRow(identifier.state, onIdentify = ::identify)
                            }
                        }
                        FallbackRow(title = "코드가 안보이나요?", action = "주변 센서 목록에서 고르기", onClick = { nearbySheetOpen = true })
                    }
                    draft.step == SettingsStep.MODEL -> ScanStepContent(
                        title = "정수기 연결",
                        guide = "정수기 모델 라벨의 QR 또는 바코드를 비춰주세요",
                        target = ScanTarget.MODEL,
                        showToast = false,
                        onCodes = { codes -> onScan(ScanTarget.MODEL, codes) },
                    ) {
                        when {
                            stepTask is SensorTask.Working -> SensorWorkingBox(stepTask.request.workingMessage())
                            stepTask is SensorTask.Failed -> SensorFailedBox(stepTask.message) { retry(stepTask) }
                            draft.model != null -> draft.model?.let { ModelRecognizedBox(it) }
                            catalogState is ModelCatalogStore.State.Failed ->
                                SensorFailedBox(catalogState.message) { scope.launch { catalog.load() } }
                            unknownModelCode != null -> UnknownModelBox(unknownModelCode.orEmpty()) {
                                openDirectModel(unknownModelCode.orEmpty())
                            }
                        }
                        if (draft.model != null && draft.asksManagement()) {
                            ManagementField(draft) { managementSheetOpen = true }
                        }
                        FallbackRow(title = "코드가 없나요?", action = "목록에서 직접 고르기", onClick = { manualModelOpen = true })
                    }
                    else -> ScanStepContent(
                        title = "통신 연결",
                        guide = "공유기 QR을 비추면 센서가 집 Wi-Fi에 연결해요",
                        target = ScanTarget.WIFI,
                        showToast = true,
                        onCodes = { codes -> onScan(ScanTarget.WIFI, codes) },
                    ) {
                        when {
                            stepTask is SensorTask.Working -> SensorWorkingBox(stepTask.request.workingMessage())
                            stepTask is SensorTask.Failed -> SensorFailedBox(stepTask.message) { retry(stepTask) }
                            draft.wifiSsid.isNotBlank() -> WifiConnectedBox(draft.wifiSsid)
                        }
                        FallbackRow(title = "QR이 없나요?", action = "Wi-Fi 이름• 비밀번호 직접 입력", onClick = { wifiSheetOpen = true })
                    }
                }
            }
        }

        // Bottom action (button/Large), same frame as the other Figma screens
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 24.dp),
        ) {
            val (label, enabled, action) = when {
                manualModelOpen -> {
                    val request = when {
                        directModelOpen -> directModelRequest(directCode, directCycles)
                        catalog != null -> models?.find { it.id == pickedModelId }?.let { manualModelRequest(catalogModelChoice(it)) }
                        else -> manualModelRequest()
                    }
                    Triple("이 모델로 설정", request != null && task !is SensorTask.Working) {
                        manualModelOpen = false
                        directModelOpen = false
                        unknownModelCode = null
                        if (request != null && !draft.hasAccepted(request)) send(request)
                    }
                }
                draft.step == SettingsStep.PURIFIER -> Triple("다음", draft.canAdvance() && !awaitsPurifier) { scanGuideOpen = true }
                draft.step == SettingsStep.NETWORK -> Triple("완료", draft.canAdvance() && task !is SensorTask.Working) {
                    if (server == null) CompletedSettingsStore.save(context.settingsKey, draft)
                    onFinished(purifierId.takeIf { server != null })
                }
                else -> Triple("다음", draft.canAdvance() && task !is SensorTask.Working) { draft = draft.advance() }
            }
            PloCareButton(
                text = label,
                onClick = action,
                size = PloCareButtonSize.Large,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }

    // Android can restore this sheet open; it starts the sensor steps.
    if (scanGuideOpen && !awaitsPurifier) {
        ScanGuideSheet(
            onDismiss = { scanGuideOpen = false },
            onStart = {
                scanGuideOpen = false
                draft = draft.advance()
            },
        )
    }

    if (pressureSheetOpen) {
        PressureSheet(
            initial = draft.pressure,
            onDismiss = { pressureSheetOpen = false },
            onSelect = { option ->
                pressureSheetOpen = false
                draft = draft.copy(pressure = option)
            },
        )
    }

    if (managementSheetOpen) {
        ManagementSheet(
            model = draft.knownModel,
            initial = draft.management,
            onDismiss = { managementSheetOpen = false },
            onSelect = { type ->
                managementSheetOpen = false
                draft = draft.copy(management = type)
            },
        )
    }

    if (lastReplacementSheetOpen) {
        LastReplacementSheet(
            initial = draft.lastReplacement,
            today = remember { serverToday() },
            onDismiss = { lastReplacementSheetOpen = false },
            onSelect = { answer ->
                lastReplacementSheetOpen = false
                draft = draft.copy(lastReplacement = answer)
            },
        )
    }

    if (nearbySheetOpen) {
        NearbySensorPicker(
            // A running search may be replaced by another sensor; nothing else runs on step 2.
            connectEnabled = (task as? SensorTask.Working)?.request.let { it == null || it is SensorRequest.Connect },
            onDismiss = { nearbySheetOpen = false },
            onConnect = { request ->
                nearbySheetOpen = false
                if (task !is SensorTask.Working) task = null
                submit(request)
            },
        )
    }

    if (wifiSheetOpen) {
        ManualWifiSheet(
            connectEnabled = task !is SensorTask.Working,
            onDismiss = { wifiSheetOpen = false },
            onConnect = { request ->
                wifiSheetOpen = false
                task = null
                submit(request)
            },
        )
    }
}

/** The nearby sensor sheet with its own BLE scan, which starts when the sheet opens. */
@Composable
internal fun NearbySensorPicker(
    connectEnabled: Boolean = true,
    onDismiss: () -> Unit,
    onConnect: (SensorRequest.Connect) -> Unit,
) {
    val bluetooth = rememberBluetoothPermission()
    val scope = rememberCoroutineScope()
    var scan by remember { mutableStateOf<NearbyScan>(NearbyScan.Scanning) }

    fun rescan() {
        if (!sensorBleSupported) {
            scan = NearbyScan.Failed(BLE_UNSUPPORTED_MESSAGE)
            return
        }
        scan = NearbyScan.Scanning
        bluetooth.request { granted ->
            if (!granted) {
                scan = NearbyScan.Failed(BLE_PERMISSION_MESSAGE)
                return@request
            }
            scope.launch {
                scan = try {
                    NearbyScan.Found(scanSensors())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    NearbyScan.Failed(e.sensorFailureMessage())
                }
            }
        }
    }

    LaunchedEffect(Unit) { rescan() }
    NearbySensorSheet(
        scan = scan,
        connectEnabled = connectEnabled,
        onRescan = ::rescan,
        onDismiss = onDismiss,
        onConnect = onConnect,
    )
}

/** State of the nearby sensor sheet's BLE scan. */
internal sealed interface NearbyScan {
    data object Scanning : NearbyScan

    data class Found(val sensors: List<NearbySensor>) : NearbyScan

    data class Failed(val message: String) : NearbyScan
}

/** A failure after the sensor joined Wi-Fi: only the server registration is missing. */
private class RegistrationFailure(val reason: Exception) : Exception(reason)

/** The BLE request in progress or the last failed one; success clears it and updates the draft. */
private sealed interface SensorTask {
    val request: SensorRequest

    /** [found] turns true once the sensor of a [SensorRequest.Connect] advertises. */
    data class Working(override val request: SensorRequest, val found: Boolean = false) : SensorTask

    data class Failed(override val request: SensorRequest, val message: String) : SensorTask
}

@Composable
private fun WizardCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PloCareColor.White, RoundedCornerShape(12.dp))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp),
        content = content,
    )
}

@Composable
private fun CardTitle(text: String) {
    Text(
        text = text,
        style = PloCareTheme.typography.titleMid,
        color = PloCareColor.TextMain,
        modifier = Modifier.semantics { heading() },
    )
}

// Step 1 (79:2246): pressure check and the model/filter summary
@Composable
private fun ColumnScope.PurifierStepContent(
    draft: SettingsDraft,
    /** Set while the registered purifier is not known yet. */
    loading: DeviceLoadState?,
    onRetry: () -> Unit,
    onPressureClick: () -> Unit,
    onManagementClick: () -> Unit,
    onLastReplacementClick: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        CardTitle("감압밸브 확인")
        FieldGroup(label = "설정 압력") {
            SelectBox(label = "설정 압력", value = draft.pressure?.summary, placeholder = "압력을 선택해주세요", onClick = onPressureClick)
            HelpText("감압밸브에 적힌 압력(kgf/cm²)을 골라 주세요 • 바코드 없음")
        }
        // Asked here only when the model is known already; otherwise step 3 asks after the model.
        if (!draft.serverSetup || draft.asksManagement()) ManagementField(draft, onManagementClick)
        if (draft.asksLastReplacement && loading == null) LastReplacementField(draft.lastReplacement, onLastReplacementClick)
    }
    Box(modifier = Modifier.fillMaxWidth().height(1.dp).background(colors.Black10))
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        CardTitle("모델 • 필터 확인")
        when (loading) {
            null, DeviceLoadState.Ready -> Unit
            DeviceLoadState.Loading -> SensorWorkingBox("등록한 정수기를 불러오고 있어요")
            is DeviceLoadState.Failed -> SensorFailedBox(loading.message, onRetry)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.Black0Surface, RoundedCornerShape(12.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            draft.modelSummaryRows().forEach { (label, value) ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(text = label, style = typography.labelMid, color = colors.TextMain)
                    Text(
                        text = value,
                        style = typography.labelMid,
                        color = if (value == UNKNOWN_VALUE) colors.Black40Ghost else colors.TextMain,
                    )
                }
            }
        }
    }
}

/** In-house field (user decision 2026-12-19): Figma has no management type in the wizard. */
@Composable
private fun ManagementField(draft: SettingsDraft, onClick: () -> Unit) {
    FieldGroup(label = "관리 유형") {
        SelectBox(
            label = "관리 유형",
            value = draft.management?.let { draft.knownModel.typeLabel(it) },
            placeholder = "관리 유형을 선택해주세요",
            onClick = onClick,
        )
        HelpText("관리 유형에 따라 필터 교체 주기가 달라져요")
    }
}

/** In-house field: without it a purifier in use would count its filters as new. */
@Composable
private fun LastReplacementField(answer: LastReplacement?, onClick: () -> Unit) {
    FieldGroup(label = "마지막 필터 교체일 (선택)") {
        SelectBox(
            label = "마지막 필터 교체일",
            value = answer?.let { lastReplacementLabel(it, serverToday()) },
            placeholder = "쓰던 정수기면 골라 주세요",
            onClick = onClick,
        )
        HelpText("비워 두면 오늘 교체한 것으로 계산해요")
    }
}

// Steps 2-4 (79:3086, 79:3305, 94:4460): live camera in the Figma photo slot, then status and fallback rows
@Composable
private fun ColumnScope.ScanStepContent(
    title: String,
    guide: String,
    target: ScanTarget,
    showToast: Boolean,
    onCodes: (List<String>) -> Unit,
    status: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            CardTitle(title)
            Text(text = guide, style = PloCareTheme.typography.labelMid, color = PloCareColor.TextMain)
        }
        ScannerFrame(target = target, showToast = showToast, onCodes = onCodes)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = status)
}

@Composable
internal fun ScannerFrame(target: ScanTarget, showToast: Boolean, onCodes: (List<String>) -> Unit) {
    val colors = PloCareColor
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(258.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.Black0Surface),
    ) {
        CodeScannerView(
            frame = target.frame,
            onCodesScanned = onCodes,
            modifier = Modifier.fillMaxSize(),
            permissionPrompt = { requestPermission ->
                ScannerNotice(
                    title = "카메라 권한이 필요합니다",
                    body = "코드를 비추려면 카메라 접근을 허용해 주세요.",
                    bottomInset = showToast,
                ) {
                    PloCareButton(text = "권한 허용", onClick = requestPermission, size = PloCareButtonSize.Small)
                }
            },
            fallback = {
                ScannerNotice(
                    title = "카메라 스캔을 사용할 수 없습니다",
                    body = "이 기기에서는 카메라로 코드를 읽을 수 없어요.",
                    bottomInset = showToast,
                )
            },
        )
        if (showToast) {
            // Figma toast (x22, y204, 278 wide); the backdrop blur is skipped like the GNB blur.
            Text(
                text = "QR, 바코드 모두 인식해요",
                style = PloCareTheme.typography.labelMid,
                color = colors.White,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 22.dp, end = 22.dp, bottom = 22.dp)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.8f), RoundedCornerShape(8.dp))
                    .padding(10.dp),
            )
        }
    }
}

@Composable
private fun ScannerNotice(
    title: String,
    body: String,
    bottomInset: Boolean,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(start = 24.dp, top = 16.dp, end = 24.dp, bottom = if (bottomInset) 70.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
    ) {
        Text(
            text = title,
            style = PloCareTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = PloCareColor.TextMain,
            textAlign = TextAlign.Center,
        )
        Text(
            text = body,
            style = PloCareTheme.typography.labelMid,
            color = PloCareColor.Black50Muted,
            textAlign = TextAlign.Center,
        )
        action?.invoke()
    }
}

@Composable
private fun StatusBox(
    verticalAlignment: Alignment.Vertical = Alignment.CenterVertically,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = PloCareColor
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.PrimaryContainerLight, shape)
            .border(1.dp, colors.GradientSecondary, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = verticalAlignment,
    ) {
        content()
    }
}

private val statusTitleStyle @Composable get() =
    PloCareTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)

// 79:3086 found state with the `연결중` badge; `연결됨` (no Figma frame) once the session is up
@Composable
private fun SensorFoundBox(sensorCode: String, badge: String) {
    val colors = PloCareColor
    StatusBox {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painter = painterResource(Res.drawable.ic_check_thin), contentDescription = null, tint = colors.GradientMain)
            Text(text = "센서 ${sensorCode}를 찾았어요", style = statusTitleStyle, color = colors.Primary)
        }
        Text(
            text = badge,
            style = badgeTextStyle(),
            color = colors.Primary,
            modifier = Modifier
                .background(colors.PrimaryTint, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp),
        )
    }
}

/**
 * In-house row (no Figma frame): tells the connected sensor from others nearby by its blinking LED. It appears below
 * the camera when the sensor connects, often below the visible area, so it scrolls itself into view then.
 */
@Composable
private fun IdentifyRow(state: IdentifyState, onIdentify: () -> Unit) {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(requester) {
        // The row has no position before its first frame.
        withFrameNanos { }
        requester.bringIntoView()
    }
    Box(modifier = Modifier.fillMaxWidth().bringIntoViewRequester(requester)) {
        when (state) {
            IdentifyState.Idle ->
                FallbackRow(title = "센서 찾기", action = "센서 불빛을 ${IDENTIFY_BLINK_SECONDS}초 동안 깜빡이기", onClick = onIdentify)
            IdentifyState.Sending -> SensorWorkingBox("센서에 신호를 보내고 있어요")
            IdentifyState.Blinking -> SensorWorkingBox("센서 불빛이 깜빡이고 있어요")
            is IdentifyState.Failed -> SensorFailedBox(state.message, onRetry = onIdentify)
        }
    }
}

// BLE progress and result boxes have no Figma frame; they reuse the StatusBox style.
@Composable
internal fun SensorWorkingBox(message: String) {
    StatusBox {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = PloCareColor.GradientMain,
            strokeWidth = 2.dp,
        )
        Text(text = message, style = statusTitleStyle, color = PloCareColor.Primary, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun WifiConnectedBox(ssid: String) {
    val colors = PloCareColor
    StatusBox {
        Icon(painter = painterResource(Res.drawable.ic_check_thin), contentDescription = null, tint = colors.GradientMain)
        Text(text = "센서가 ${ssid}에 연결했어요", style = statusTitleStyle, color = colors.Primary, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun SensorFailedBox(message: String, onRetry: () -> Unit) {
    val colors = PloCareColor
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.StatusAlertContainer, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = message, style = PloCareTheme.typography.labelMid, color = colors.TextMain)
        PloCareButton(text = "다시 시도", onClick = onRetry, size = PloCareButtonSize.Small)
    }
}

/** A scanned code that no catalog model has; it can be another barcode of the label. */
@Composable
private fun UnknownModelBox(code: String, onRegister: () -> Unit) {
    val colors = PloCareColor
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.Black0Surface, shape)
            .border(1.dp, colors.Black10, shape)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "'$code'는 모델 목록에 없는 코드예요. 라벨의 다른 바코드를 비추거나 직접 등록해 주세요.",
            style = PloCareTheme.typography.labelMid,
            color = colors.TextMain,
        )
        PloCareButton(text = "이 코드로 직접 등록", onClick = onRegister, size = PloCareButtonSize.Small)
    }
}

// 79:3305 recognized model box
@Composable
private fun ModelRecognizedBox(model: PurifierModelChoice) {
    val colors = PloCareColor
    StatusBox(verticalAlignment = Alignment.Top) {
        Icon(painter = painterResource(Res.drawable.ic_check_thin), contentDescription = null, tint = colors.GradientMain)
        Column(modifier = Modifier.weight(1f)) {
            Text(text = model.recognizedHeadline(), style = statusTitleStyle, color = colors.Primary)
            Text(text = model.filterCountLine(), style = badgeTextStyle(), color = colors.Primary)
        }
    }
}

// Figma badge/caption text: Regular 13/22, -0.03em
@Composable
private fun badgeTextStyle() = PloCareTheme.typography.gnbLabel.copy(
    fontWeight = FontWeight.Normal,
    lineHeight = 22.sp,
    letterSpacing = (-0.39).sp,
)

@Composable
internal fun FallbackRow(title: String, action: String, onClick: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.Black0Surface, shape)
            .border(1.dp, colors.Black10, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(text = title, style = typography.labelLarge.copy(fontWeight = FontWeight.Bold), color = colors.TextMain)
            Text(text = action, style = typography.labelLarge, color = colors.TextMain)
        }
        Icon(
            painter = painterResource(Res.drawable.ic_chevron_forward),
            contentDescription = null,
            tint = colors.Black50Muted,
        )
    }
}

// 94:4155 manual model selection inside step 3 without a server; the selects show the Figma sample.
@Composable
private fun ColumnScope.ManualModelContent() {
    val model = sampleModelChoice
    var makerGroup by rememberSaveable { mutableStateOf(MakerGroup.MAJOR) }

    Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
        CardTitle("모델 • 필터 확인")
        FieldGroup(label = "제조사 구분") {
            Row(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MakerGroup.entries.forEach { group ->
                    PloCareChip(text = group.label, selected = group == makerGroup, onClick = { makerGroup = group })
                }
            }
        }
        FieldGroup(label = "제조사") {
            SelectBox(label = "제조사", value = model.makerName, placeholder = "")
        }
        FieldGroup(label = "모델명") {
            SelectBox(label = "모델명", value = model.modelName, placeholder = "")
            HelpText("정수기 옆면•뒷면 모델 라벨의 QR•바코드를 찍으면 자동 선택돼요")
        }
        FieldGroup(label = "필터 구성") {
            FilterTags(model.filters)
        }
    }
}

@Composable
private fun FieldGroup(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = PloCareTheme.typography.labelMid, color = PloCareColor.TextMain)
        content()
    }
}

@Composable
private fun HelpText(text: String) {
    Text(text = text, style = PloCareTheme.typography.labelMid, color = PloCareColor.GradientMain)
}

/**
 * Figma select box (247:6159). The maker and model boxes of the sample model open nothing.
 */
@Composable
private fun SelectBox(label: String, value: String?, placeholder: String, onClick: () -> Unit = {}) {
    val colors = PloCareColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.Black0Surface)
            .clickable(role = Role.DropdownList, onClickLabel = "$label 선택", onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = value ?: placeholder,
            style = PloCareTheme.typography.labelLarge,
            color = if (value == null) colors.Black30 else colors.TextMain,
            modifier = Modifier.weight(1f),
        )
        Icon(painter = painterResource(Res.drawable.ic_chevron_down), contentDescription = null, tint = colors.TextMain)
    }
}

// Scan guide sheet (79:3029), opened by step 1 `다음`
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScanGuideSheet(onDismiss: () -> Unit, onStart: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val steps = listOf(
        "센서 연결" to "센서 QR• 바코드 → 휴대폰과 블루투스 연결",
        "정수기 인식" to "모델 QR• 바코드 → 블루투스로 센서에 저장",
        "Wi-Fi 연결" to "공유기 QR → 센서가 Wi-Fi로 통신",
    )
    PloCareBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "카메라로 스캔",
                    style = typography.titleLarge,
                    color = colors.TextMain,
                    modifier = Modifier.semantics { heading() },
                )
                Text(text = "이 순서대로 연결해요", style = typography.labelMidMedium, color = colors.GrayChateau)
            }
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                steps.forEachIndexed { index, (title, detail) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.Black0Surface, RoundedCornerShape(12.dp))
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .background(colors.White, CircleShape)
                                .border(1.dp, colors.PrimaryTint, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "${index + 1}",
                                style = typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    letterSpacing = (-0.54).sp,
                                ),
                                color = colors.GradientMain,
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = title, style = typography.bodyLarge, color = colors.TextMain)
                            Text(text = detail, style = typography.labelMidMedium, color = colors.Black50Muted)
                        }
                    }
                }
            }
            PloCareButton(
                text = "스캔 시작",
                onClick = onStart,
                size = PloCareButtonSize.Large,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
