package com.senplo.plocare.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.contentDataType
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.senplo.plocare.domain.filter.ManagementType
import com.senplo.plocare.ui.components.PloCareBottomSheet
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareCheckMark
import com.senplo.plocare.ui.components.PloCareCheckboxStyle
import com.senplo.plocare.ui.components.PloCareMonthCalendar
import com.senplo.plocare.ui.components.PloCareTextField
import com.senplo.plocare.ui.consumer.filtercare.replacementDayLabel
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_check_thin

/*
 * In-house wizard sheets drawn after the designer contract ended (2026-12-12, file `PloCare 시안 - 미제공 화면`).
 * The drafts use Noto Sans KR because Figma MCP cannot pick Pretendard; the app keeps Pretendard, and the
 * draft Bold stands in for SemiBold.
 */

/** Shared sheet frame of the drafts: 20/24 side padding, 24 bottom, 24 gap, title 22 and grey subtitle. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WizardSheet(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    PloCareBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = title,
                    style = typography.titleLarge,
                    color = colors.TextMain,
                    modifier = Modifier.semantics { heading() },
                )
                Text(text = subtitle, style = typography.labelMidMedium, color = colors.GrayChateau)
            }
            content()
        }
    }
}

@Composable
private fun SheetField(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = PloCareTheme.typography.labelMid, color = PloCareColor.TextMain)
        content()
    }
}

// Draft 523:1858: pressure option rows (component 522:1867) and `선택 완료`
@Composable
internal fun PressureSheet(
    initial: PressureOption?,
    onDismiss: () -> Unit,
    onSelect: (PressureOption) -> Unit,
) = OptionSheet(
    title = "설정 압력 선택",
    subtitle = "감압밸브에 적힌 압력을 골라 주세요",
    options = PressureOption.entries,
    label = { it.label },
    caption = { it.caption },
    initial = initial,
    onDismiss = onDismiss,
    onSelect = onSelect,
)

/** No draft yet: the management type reuses the pressure sheet's frame. */
@Composable
internal fun ManagementSheet(
    model: PurifierModelChoice?,
    initial: ManagementType?,
    onDismiss: () -> Unit,
    onSelect: (ManagementType) -> Unit,
) = OptionSheet(
    title = "관리 유형 선택",
    subtitle = "정수기를 어떻게 관리하는지 골라 주세요",
    options = model.sortedManagementOptions(),
    label = { model.typeLabel(it) },
    caption = { model?.managementCaption(it) },
    initial = initial,
    onDismiss = onDismiss,
    onSelect = onSelect,
)

private enum class LastReplacementOption(val label: String) {
    NEW("새 정수기예요"),
    DATE("날짜를 골라요"),
    UNKNOWN("잘 모르겠어요"),
}

/** No draft yet: asks when the filters were last replaced, with the calendar of the replacement record. */
@Composable
internal fun LastReplacementSheet(
    initial: LastReplacement?,
    today: LocalDate,
    onDismiss: () -> Unit,
    onSelect: (LastReplacement) -> Unit,
) {
    var date by remember { mutableStateOf((initial as? LastReplacement.On)?.date) }
    OptionSheet(
        title = "마지막으로 필터를 교체한 날",
        subtitle = "대략적인 날짜도 괜찮아요. 교체할 날을 이 날부터 계산해요",
        options = LastReplacementOption.entries,
        label = { it.label },
        caption = {
            when (it) {
                LastReplacementOption.NEW -> "오늘부터 계산해요"
                LastReplacementOption.DATE -> date?.let { day -> replacementDayLabel(day, today) } ?: "달력에서 골라 주세요"
                LastReplacementOption.UNKNOWN -> "오늘부터 계산해요 • 실제보다 늦게 알려 드릴 수 있어요"
            }
        },
        initial = when (initial) {
            null -> null
            LastReplacement.NewPurifier -> LastReplacementOption.NEW
            is LastReplacement.On -> LastReplacementOption.DATE
            LastReplacement.Unknown -> LastReplacementOption.UNKNOWN
        },
        onDismiss = onDismiss,
        isReady = { it != LastReplacementOption.DATE || date != null },
        detail = { option ->
            if (option == LastReplacementOption.DATE) {
                PloCareMonthCalendar(selected = date, range = lastReplacementRange(today)) { date = it }
            }
        },
        onSelect = { option ->
            onSelect(
                when (option) {
                    LastReplacementOption.NEW -> LastReplacement.NewPurifier
                    LastReplacementOption.DATE -> LastReplacement.On(checkNotNull(date))
                    LastReplacementOption.UNKNOWN -> LastReplacement.Unknown
                },
            )
        },
    )
}

@Composable
private fun <T : Any> OptionSheet(
    title: String,
    subtitle: String,
    options: List<T>,
    label: (T) -> String,
    initial: T?,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
    caption: (T) -> String? = { null },
    /** False while the chosen option still needs an answer in its [detail]. */
    isReady: (T) -> Boolean = { true },
    /** Shown right below the chosen option. */
    detail: @Composable (T) -> Unit = {},
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    var selected by rememberSaveable { mutableStateOf(initial) }

    WizardSheet(title = title, subtitle = subtitle, onDismiss = onDismiss) {
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            options.forEach { option ->
                val isSelected = option == selected
                val shape = RoundedCornerShape(12.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(shape)
                        .background(if (isSelected) colors.SelectedCardSurface else colors.Black0Surface, shape)
                        .then(if (isSelected) Modifier.border(1.dp, colors.GradientMain, shape) else Modifier)
                        .selectable(selected = isSelected, role = Role.RadioButton) { selected = option }
                        .padding(horizontal = 18.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = label(option),
                            style = typography.bodyLarge.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = colors.TextMain,
                        )
                        caption(option)?.let {
                            Text(text = it, style = typography.labelMidMedium, color = colors.Black50Muted)
                        }
                    }
                    if (isSelected) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_check_thin),
                            contentDescription = null,
                            tint = colors.GradientMain,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                if (isSelected) detail(option)
            }
        }
        PloCareButton(
            text = "선택 완료",
            onClick = { selected?.let(onSelect) },
            size = PloCareButtonSize.Large,
            enabled = selected?.let(isReady) == true,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

// Draft 523:1897: sensors found over BLE (radio rows 522:1881), the label code field (522:1888), `다시 찾기` and `연결`
@Composable
internal fun NearbySensorSheet(
    scan: NearbyScan,
    connectEnabled: Boolean,
    onRescan: () -> Unit,
    onDismiss: () -> Unit,
    onConnect: (SensorRequest.Connect) -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    // The label code is a device secret: keep it out of saved instance state.
    var pop by remember { mutableStateOf("") }
    val sensors = (scan as? NearbyScan.Found)?.sensors.orEmpty()
    // Default to the strongest sensor; keep a choice that is still listed after `다시 찾기`.
    val chosen = selected?.takeIf { name -> sensors.any { it.name == name } } ?: sensors.firstOrNull()?.name
    val request = chosen?.let { nearbyConnectRequest(it, pop) }

    WizardSheet(
        title = "주변 센서 목록",
        subtitle = "블루투스로 찾은 센서예요 • 센서 라벨의 이름과 같은 센서를 골라 주세요",
        onDismiss = onDismiss,
    ) {
        Column(modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            when (scan) {
                NearbyScan.Scanning -> Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = colors.GradientMain,
                        strokeWidth = 2.dp,
                    )
                    Text(text = "주변 센서를 찾고 있어요", style = typography.labelLarge, color = colors.TextMain)
                }
                is NearbyScan.Failed -> SheetNotice(scan.message)
                is NearbyScan.Found -> if (sensors.isEmpty()) {
                    SheetNotice(NEARBY_EMPTY_MESSAGE)
                } else {
                    Column(modifier = Modifier.selectableGroup()) {
                        sensors.forEach { sensor ->
                            val isSelected = sensor.name == chosen
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 58.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .selectable(selected = isSelected, role = Role.RadioButton) { selected = sensor.name }
                                    .padding(vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = sensor.name, style = typography.labelLarge, color = colors.TextMain)
                                    Text(
                                        text = signalCaption(sensor.rssi),
                                        style = typography.labelMidMedium,
                                        color = colors.Black50Muted,
                                    )
                                }
                                PloCareCheckMark(
                                    checked = isSelected,
                                    uncheckedStyle = PloCareCheckboxStyle.OutlineEmpty,
                                    shape = CircleShape,
                                )
                            }
                        }
                    }
                }
            }
        }
        SheetField(label = "인증 코드") {
            PloCareTextField(
                value = pop,
                onValueChange = { pop = it.take(POP_INPUT_LIMIT) },
                placeholder = "센서 라벨에 적힌 8자리 코드",
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Done,
                ),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PloCareButton(
                text = "다시 찾기",
                onClick = onRescan,
                variant = PloCareButtonVariant.Secondary,
                enabled = scan != NearbyScan.Scanning,
                modifier = Modifier.weight(1f),
            )
            PloCareButton(
                text = "연결",
                onClick = { request?.let(onConnect) },
                enabled = request != null && connectEnabled,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun SheetNotice(message: String) {
    Text(
        text = message,
        style = PloCareTheme.typography.labelMid,
        color = PloCareColor.Black50Muted,
        modifier = Modifier.padding(vertical = 16.dp),
    )
}

// Draft 522:1905: Wi-Fi name and password fields (522:1888 with the `표시` trailing text) and `연결`
@Composable
internal fun ManualWifiSheet(
    connectEnabled: Boolean,
    onDismiss: () -> Unit,
    onConnect: (SensorRequest.Wifi) -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    var ssid by rememberSaveable { mutableStateOf("") }
    // The password stays out of saved instance state.
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    val request = manualWifiRequest(ssid, password)

    WizardSheet(
        title = "Wi-Fi 직접 입력",
        subtitle = "2.4GHz Wi-Fi만 연결할 수 있어요 • 5G가 붙은 이름은 고르지 마세요",
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
            SheetField(label = "Wi-Fi 이름") {
                PloCareTextField(
                    value = ssid,
                    onValueChange = { ssid = it },
                    placeholder = "Wi-Fi 이름을 입력해 주세요",
                    modifier = Modifier.notAutofilled(),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Next),
                )
            }
            SheetField(label = "비밀번호") {
                PloCareTextField(
                    value = password,
                    onValueChange = { password = it },
                    placeholder = "비밀번호를 입력해 주세요",
                    modifier = Modifier.notAutofilled(),
                    keyboardOptions = KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                    ),
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingContent = {
                        Box(
                            modifier = Modifier
                                .touchTargetInTextLine()
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(
                                    role = Role.Button,
                                    onClickLabel = if (showPassword) "비밀번호 숨기기" else "비밀번호 표시",
                                ) { showPassword = !showPassword }
                                .padding(horizontal = 4.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            Text(
                                text = if (showPassword) "숨김" else "표시",
                                style = typography.labelMidMedium,
                                color = colors.Primary,
                            )
                        }
                    },
                )
            }
        }
        PloCareButton(
            text = "연결",
            onClick = { request?.let(onConnect) },
            size = PloCareButtonSize.Large,
            enabled = request != null && connectEnabled,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

internal const val NEARBY_EMPTY_MESSAGE = "주변에서 센서를 찾지 못했어요. 센서 전원을 확인하고 휴대폰을 가까이 댄 뒤 다시 찾아 주세요."

/** Room for pasted spaces around the 8-character code; [normalizePop] trims them. */
private const val POP_INPUT_LIMIT = 16

/** At least 48 dp in both directions, but as high as a text line for the layout, so that the field stays 48 dp high. */
private fun Modifier.touchTargetInTextLine(): Modifier = layout { measurable, constraints ->
    val target = 48.dp.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(minWidth = target.coerceAtMost(constraints.maxWidth), minHeight = target, maxHeight = maxOf(target, constraints.maxHeight)),
    )
    val lineHeight = 24.dp.roundToPx().coerceAtMost(placeable.height)
    layout(placeable.width, lineHeight) { placeable.place(0, (lineHeight - placeable.height) / 2) }
}

/** Keeps the router's name and password out of password managers, which would save them as a PloCare login (UI-08). */
private fun Modifier.notAutofilled(): Modifier = semantics { contentDataType = ContentDataType.None }
