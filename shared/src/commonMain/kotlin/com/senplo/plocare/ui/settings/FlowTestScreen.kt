package com.senplo.plocare.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.senplo.plocare.domain.filter.PurifierSensor
import com.senplo.plocare.sensor.SensorCalibration
import com.senplo.plocare.sensor.SensorLabel
import com.senplo.plocare.sensor.SensorSetupSession
import com.senplo.plocare.sensor.rememberBluetoothPermission
import com.senplo.plocare.sensor.sensorBleSupported
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareChip
import com.senplo.plocare.ui.components.PloCareTextField
import com.senplo.plocare.ui.consumer.support.SupportHeader
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * 1-minute flow test (drafts 535:1952, 535:1999, 535:2048; user decision 2026-12-04), opened from the wizard
 * `테스트` pill. The sensor reports its totals at the start and at the end; during the test the screen shows only
 * whether water is detected. With a registered sensor the screen also offers the flow calibration, except for a tank
 * purifier, whose test never shows liters.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun FlowTestScreen(
    deviceTitle: String,
    draft: SettingsDraft?,
    onBack: () -> Unit,
    /** Registered sensors of the purifier; empty without a server. */
    sensors: List<PurifierSensor> = emptyList(),
    /**
     * False for a tank purifier: the test then tells only whether water is detected, and no calibration starts. Null
     * does the same until the type is known. This and [sensors] can change while the test runs.
     */
    showsAmount: Boolean? = true,
    /** Sends a calibration of the sensor with this server ID and returns the flow rate in mL/min. */
    onCalibrate: (suspend (sensorId: String, SensorCalibration) -> Int)? = null,
    /** Stored label codes of a purifier that the server has; null leaves only the scan. */
    codes: StoredSensorCodes? = null,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val setup = remember { SensorSetupSession() }
    DisposableEffect(setup) { onDispose { setup.release() } }
    val test = rememberFlowTestController(setup, sensors, codes = codes)
    val bluetooth = rememberBluetoothPermission()
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var calibration by remember { mutableStateOf<FlowCalibrationController?>(null) }
    val state = test.state

    fun start(block: suspend () -> Unit) {
        val previous = job
        previous?.cancel()
        job = scope.launch {
            previous?.join()
            block()
        }
    }

    fun connect(label: SensorLabel, stored: Boolean = false) = bluetooth.request { granted ->
        if (granted) start { test.connect(label, stored) } else test.fail(BLE_PERMISSION_MESSAGE, label)
    }

    fun scan() {
        // A sensor with an open link does not advertise, so the list of nearby sensors would miss it.
        start { setup.close() }
        test.chooseOtherSensor()
    }

    // The label of a finished setup is still in memory; otherwise its code can be stored on the phone.
    LaunchedEffect(Unit) {
        val label = draft?.sensorLabel()
        when {
            !sensorBleSupported -> test.fail(BLE_UNSUPPORTED_MESSAGE)
            label != null -> connect(label)
            else -> start { test.findStored()?.let { connect(it, stored = true) } }
        }
    }

    fun goBack() {
        if (calibration == null) return onBack()
        start { }
        calibration = null
        test.reset()
    }
    BackHandler(enabled = calibration != null) { goBack() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.Background)
            .statusBarsPadding(),
    ) {
        SupportHeader(title = if (calibration == null) "1분 유량 테스트" else "유량 보정", onBack = ::goBack)

        val active = calibration
        if (active != null) {
            CalibrationContent(active, start = ::start, onDone = ::goBack, modifier = Modifier.weight(1f))
            return@Column
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, top = 24.dp, end = 12.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TestCard {
                Text(text = deviceTitle, style = typography.titleMid, color = colors.TextMain)
                Text(
                    text = draft?.model?.let { model ->
                        listOf(model.makerName, model.modelName, "필터 ${model.filters.size}개")
                            .filter { it.isNotBlank() }.joinToString(" • ")
                    } ?: UNKNOWN_VALUE,
                    style = typography.labelMidMedium,
                    color = colors.Black50Muted,
                )
            }

            when (state) {
                FlowTestState.LookingUp -> SensorWorkingBox("이 정수기의 센서를 확인하고 있어요")
                FlowTestState.NeedsSensor -> SensorPickerCard(sensors, test.scanReason, onLabel = { connect(it) })
                is FlowTestState.Connecting -> SensorWorkingBox("센서 ${state.sensorName}와 연결하고 있어요")
                is FlowTestState.Failed -> {
                    val label = test.label
                    if (!sensorBleSupported) {
                        NoticeText(state.message)
                    } else {
                        SensorFailedBox(state.message) { if (label != null) connect(label) else test.chooseOtherSensor() }
                    }
                }
                else -> TestProgressCard(state, showsAmount)
            }
            if (sensorBleSupported && test.canChooseSensor) {
                FallbackRow(title = "다른 센서인가요?", action = "센서 라벨 다시 비추기", onClick = ::scan)
            }

            // Read once, so that the calibration gets the label and the ID of the same sensor.
            val sensorLabel = test.label
            val sensorId = sensorLabel?.let { label -> sensors.find { it.hasName(label.name) } }?.id
            if (sensorId != null && onCalibrate != null) {
                when (calibrationOffer(state, isRegisteredSensor = true, showsAmount)) {
                    CalibrationOffer.HIDDEN -> Unit
                    CalibrationOffer.BLOCKED -> TestCard { NoticeText(TANK_CALIBRATION_MESSAGE) }
                    CalibrationOffer.AVAILABLE ->
                        FallbackRow(title = "실제 양과 다른가요?", action = "물을 받아서 유량 보정하기", onClick = {
                            calibration = FlowCalibrationController(setup, sensorLabel, submit = { onCalibrate(sensorId, it) })
                        })
                }
            }
        }

        BottomActions {
            when (state) {
                is FlowTestState.Running, FlowTestState.Finishing -> PloCareButton(
                    text = "중지",
                    onClick = {
                        start { }
                        test.reset()
                    },
                    size = PloCareButtonSize.Large,
                    variant = PloCareButtonVariant.Secondary,
                    enabled = state is FlowTestState.Running,
                    modifier = Modifier.fillMaxWidth(),
                )
                is FlowTestState.Done -> {
                    PloCareButton(
                        text = "다시 테스트",
                        onClick = { start(test::run) },
                        size = PloCareButtonSize.Large,
                        variant = PloCareButtonVariant.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                    PloCareButton(
                        text = "완료",
                        onClick = onBack,
                        size = PloCareButtonSize.Large,
                        modifier = Modifier.weight(1f),
                    )
                }
                else -> PloCareButton(
                    text = "테스트 시작",
                    onClick = { start(test::run) },
                    size = PloCareButtonSize.Large,
                    enabled = state == FlowTestState.Ready,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Keeps one controller, and with it the connection and the test, when the registered [sensors] arrive later. */
@Composable
internal fun rememberFlowTestController(
    setup: SensorSetupSession,
    sensors: List<PurifierSensor>,
    duration: Duration = FLOW_TEST_MILLIS.milliseconds,
    codes: StoredSensorCodes? = null,
): FlowTestController {
    val current by rememberUpdatedState(sensors)
    return remember(setup) { FlowTestController(setup, { current }, duration, codes = codes) }
}

/** Identifies a sensor by its label. [reason] tells why the user has to scan although the label was scanned before. */
@Composable
private fun SensorPickerCard(sensors: List<PurifierSensor>, reason: String?, onLabel: (SensorLabel) -> Unit) {
    var nearbyOpen by rememberSaveable { mutableStateOf(false) }
    TestCard {
        Text(text = "센서 라벨의 QR을 비춰 주세요", style = PloCareTheme.typography.titleMid, color = PloCareColor.TextMain)
        reason?.let {
            Text(
                text = it,
                style = PloCareTheme.typography.labelLarge,
                color = PloCareColor.TextMain,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (sensors.isNotEmpty()) {
            NoticeText("이 정수기에 등록한 센서: ${sensors.joinToString(", ") { it.bluetoothName }}")
        }
        ScannerFrame(target = ScanTarget.SENSOR, showToast = false) { codes ->
            (parseFirstScan(ScanTarget.SENSOR, codes) as? SensorRequest.Connect)?.let { onLabel(it.label) }
        }
        FallbackRow(title = "코드가 안보이나요?", action = "주변 센서 목록에서 고르기", onClick = { nearbyOpen = true })
    }
    if (nearbyOpen) {
        NearbySensorPicker(onDismiss = { nearbyOpen = false }) { request ->
            nearbyOpen = false
            onLabel(request.label)
        }
    }
}

@Composable
private fun TestProgressCard(state: FlowTestState, showsAmount: Boolean?) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val elapsed = when (state) {
        is FlowTestState.Running -> state.elapsedMillis
        FlowTestState.Finishing, is FlowTestState.Done -> FLOW_TEST_MILLIS
        else -> 0L
    }
    TestCard(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = when (state) {
                is FlowTestState.Running -> "1분 동안 물을 계속 틀어 두세요"
                FlowTestState.Finishing -> "센서에서 결과를 읽고 있어요"
                is FlowTestState.Done -> "테스트를 마쳤어요 • 물을 잠가 주세요"
                else -> "정수기 물을 틀고 시작을 눌러 주세요"
            },
            style = typography.bodyLarge,
            color = colors.TextMain,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Text(
            text = "${flowTestSecondsLeft(elapsed)}초",
            style = typography.headLarge,
            color = colors.Primary,
        )
        ProgressBar(progress = elapsed.toFloat() / FLOW_TEST_MILLIS)
        when (state) {
            is FlowTestState.Running -> Text(
                text = when (state.waterFlowing) {
                    true -> "물이 감지되고 있어요"
                    false -> "아직 물이 감지되지 않아요"
                    null -> "센서의 응답을 기다리고 있어요"
                },
                style = typography.labelLarge,
                color = if (state.waterFlowing == true) colors.Primary else colors.Black50Muted,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
            is FlowTestState.Done -> ResultContent(state.result.visibleResult(showsAmount), showsAmount)
            FlowTestState.Ready -> if (showsAmount == false) NoticeText(TANK_TEST_MESSAGE)
            else -> Unit
        }
        if (showsAmount == null) NoticeText(UNKNOWN_TYPE_MESSAGE)
    }
}

@Composable
private fun ResultContent(result: FlowTestResult, showsAmount: Boolean?) {
    if (result is FlowTestResult.Measured) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Stat(label = "흐른 양", value = "${formatOneDecimal(result.liters)} L", modifier = Modifier.weight(1f))
            Stat(label = "평균 유량", value = "${formatOneDecimal(result.litersPerMinute)} L/분", modifier = Modifier.weight(1f))
        }
    }
    flowTestNotice(result, showsAmount)?.let { NoticeText(it) }
}

@Composable
private fun CalibrationContent(
    calibration: FlowCalibrationController,
    start: (suspend () -> Unit) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val state = calibration.state
    var planned by rememberSaveable { mutableIntStateOf(calibrationVolumesMl.first()) }
    var received by rememberSaveable { mutableStateOf("") }
    val volume = calibrationVolume(received)

    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(start = 12.dp, top = 24.dp, end = 12.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (state) {
            FlowCalibrationState.Choosing, FlowCalibrationState.Starting -> TestCard {
                Text(text = "얼마나 받을까요?", style = typography.titleMid, color = colors.TextMain)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    calibrationVolumesMl.forEach { ml ->
                        PloCareChip(
                            text = volumeLabel(ml),
                            selected = planned == ml,
                            onClick = { planned = ml },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                NoticeText("계량컵이나 빈 생수병을 준비해 주세요. 시작을 누른 다음에 물을 틀고, 5분 안에 끝내 주세요.")
            }
            is FlowCalibrationState.Filling -> TestCard {
                Text(
                    text = "물을 틀어 ${volumeLabel(planned)}를 받고 잠가 주세요",
                    style = typography.titleMid,
                    color = colors.TextMain,
                )
                Text(text = formatMinutesSeconds(state.secondsLeft), style = typography.headLarge, color = colors.Primary)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = "실제로 받은 양 (mL)", style = typography.labelLarge, color = colors.TextMain)
                    PloCareTextField(
                        value = received,
                        onValueChange = { text -> received = text.filter { it.isDigit() }.take(4) },
                        placeholder = "100~5000",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    )
                }
                NoticeText("양이 다르면 눈금대로 고쳐 주세요. 컵에 받은 물만 흘려야 정확해요.")
            }
            FlowCalibrationState.Sending -> SensorWorkingBox("측정한 값을 서버에 보내고 있어요")
            is FlowCalibrationState.Done -> TestCard {
                Text(
                    text = "보정을 마쳤어요",
                    style = typography.titleMid,
                    color = colors.TextMain,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Stat(
                    label = "새 유량",
                    value = "${formatOneDecimal(state.flowMlPerMinute / 1_000.0)} L/분",
                    horizontalAlignment = Alignment.Start,
                )
                if (state.limited) {
                    NoticeText("측정한 유량이 정수기의 보통 범위를 벗어나서 가장 가까운 값으로 맞췄어요. 받은 양이 맞는지 확인해 주세요.")
                }
                NoticeText("센서가 다음에 서버로 기록을 보낼 때 적용돼요. 최대 1시간 걸리고, 이미 저장된 사용량은 바뀌지 않아요.")
            }
            is FlowCalibrationState.Failed -> SensorFailedBox(state.message) {
                val measured = state.measured
                if (measured != null) start { calibration.upload(measured) } else calibration.reset()
            }
        }
    }

    BottomActions {
        when (state) {
            is FlowCalibrationState.Filling -> {
                PloCareButton(
                    text = "다시 시작",
                    onClick = {
                        start { }
                        calibration.reset()
                    },
                    size = PloCareButtonSize.Large,
                    variant = PloCareButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
                PloCareButton(
                    text = "다 받았어요",
                    onClick = { if (volume != null) start { calibration.finish(volume) } },
                    size = PloCareButtonSize.Large,
                    enabled = volume != null,
                    modifier = Modifier.weight(1f),
                )
            }
            is FlowCalibrationState.Done -> PloCareButton(
                text = "확인",
                onClick = onDone,
                size = PloCareButtonSize.Large,
                modifier = Modifier.fillMaxWidth(),
            )
            else -> PloCareButton(
                text = "보정 시작",
                onClick = {
                    received = planned.toString()
                    start(calibration::begin)
                },
                size = PloCareButtonSize.Large,
                enabled = state == FlowCalibrationState.Choosing,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun BottomActions(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
private fun NoticeText(text: String) {
    Text(text = text, style = PloCareTheme.typography.labelMid, color = PloCareColor.Black50Muted)
}

@Composable
private fun TestCard(
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PloCareColor.White, RoundedCornerShape(12.dp))
            .padding(24.dp),
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        content()
    }
}

@Composable
private fun ProgressBar(progress: Float) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(8.dp)
            .background(PloCareColor.Black10, RoundedCornerShape(4.dp))
            .semantics { progressBarRangeInfo = ProgressBarRangeInfo(clamped, 0f..1f) },
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(clamped)
                .background(PloCareColor.GradientMain, RoundedCornerShape(4.dp)),
        )
    }
}

@Composable
private fun Stat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    horizontalAlignment: Alignment.Horizontal = Alignment.CenterHorizontally,
) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = label, style = PloCareTheme.typography.labelMidMedium, color = PloCareColor.Black50Muted)
        Text(text = value, style = PloCareTheme.typography.titleMid, color = PloCareColor.TextMain)
    }
}
