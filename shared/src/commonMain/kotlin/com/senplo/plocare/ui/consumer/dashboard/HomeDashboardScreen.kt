package com.senplo.plocare.ui.consumer.dashboard

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senplo.plocare.domain.filter.DashboardSnapshot
import com.senplo.plocare.domain.filter.FilterSnapshot
import com.senplo.plocare.domain.filter.PURIFIER_NAME_LIMIT
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.PurifierModelCatalogEntry
import com.senplo.plocare.ui.consumer.mypage.NO_SENSOR_LABEL
import com.senplo.plocare.ui.settings.ModelPicker
import com.senplo.plocare.ui.settings.PurifierAdder
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.delay
import com.senplo.plocare.ui.consumer.DeviceLoadState
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_error
import plocare.shared.generated.resources.ic_format_color_reset
import plocare.shared.generated.resources.ic_notifications_active
import plocare.shared.generated.resources.ic_unfold_more
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.senplo.plocare.domain.filter.MakerGroup
import com.senplo.plocare.ui.components.PloCareBottomSheet
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareCheckMark
import com.senplo.plocare.ui.components.PloCareCheckboxStyle
import com.senplo.plocare.ui.components.PloCareChip
import com.senplo.plocare.ui.components.PloCareConfirmDialog
import com.senplo.plocare.ui.components.PloCareTextField
import com.senplo.plocare.ui.components.PloCareToastHost
import com.senplo.plocare.ui.components.PloCareToastState
import com.senplo.plocare.ui.components.rememberToastState
import plocare.shared.generated.resources.ic_add
import plocare.shared.generated.resources.ic_chevron_down
import plocare.shared.generated.resources.ic_chevron_forward
import plocare.shared.generated.resources.ic_close
import plocare.shared.generated.resources.ic_delete
import plocare.shared.generated.resources.ic_edit
import plocare.shared.generated.resources.ic_info
import kotlin.time.Instant

/** Shows the purifier Dashboard, or the not-registered Dashboard (459:1812) when [snapshot] is null. */
@Composable
fun HomeDashboardScreen(
    devices: List<PurifierDevice>,
    snapshot: DashboardSnapshot?,
    now: Instant,
    onSelectDevice: (String) -> Unit,
    onRefreshTelemetry: suspend () -> Unit,
    onRequestReplacement: (filterIds: List<String>) -> Unit,
    onOpenDeviceSettings: () -> Unit,
    /** Removes the purifier and returns a message when that failed. */
    onRemoveDevice: suspend (String) -> String?,
    /** Renames the purifier and returns a message when that failed. */
    onRenameDevice: suspend (id: String, name: String) -> String?,
    loadState: DeviceLoadState = DeviceLoadState.Ready,
    onAddPurifier: PurifierAdder? = null,
) {
    var addSheetOpen by rememberSaveable { mutableStateOf(false) }
    var renamingId by rememberSaveable { mutableStateOf<String?>(null) }
    val toast = rememberToastState()
    val scope = rememberCoroutineScope()

    LoadFailureToast(loadState, toast)

    Box(modifier = Modifier.fillMaxSize()) {
        if (snapshot == null) {
            NoPurifierContent(onAdd = { addSheetOpen = true })
        } else {
            PurifierDashboard(
                devices = devices,
                snapshot = snapshot,
                now = now,
                onSelectDevice = onSelectDevice,
                onRefreshTelemetry = onRefreshTelemetry,
                onRequestReplacement = onRequestReplacement,
                onOpenDeviceSettings = onOpenDeviceSettings,
                onRemoveDevice = { id ->
                    scope.launch { toast.show(onRemoveDevice(id) ?: "정수기를 제거했습니다") }
                },
                onRenameDevice = { id -> renamingId = id },
                onOpenAddSheet = { addSheetOpen = true },
            )
        }

        PloCareToastHost(
            state = toast,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 30.dp),
        )
    }

    if (addSheetOpen) {
        AddPurifierSheet(onDismiss = { addSheetOpen = false }, adder = onAddPurifier)
    }

    devices.find { it.id == renamingId }?.let { device ->
        RenamePurifierSheet(
            currentName = device.nickname,
            onDismiss = { renamingId = null },
            onRename = { name -> onRenameDevice(device.id, name) },
            onRenamed = {
                renamingId = null
                toast.show("정수기 이름을 바꿨어요")
            },
        )
    }
}

/** Tells a failed refresh over a list that stays; without a list, the caller shows the failure instead. */
@Composable
private fun LoadFailureToast(loadState: DeviceLoadState, toast: PloCareToastState) {
    LaunchedEffect(loadState) {
        if (loadState is DeviceLoadState.Failed) toast.show(loadState.message)
    }
}

/** The not-registered screen for Consumer tabs that need a purifier; Figma draws only the Dashboard one. */
@Composable
fun NoPurifierScreen(onAddPurifier: PurifierAdder? = null, loadState: DeviceLoadState = DeviceLoadState.Ready) {
    var addSheetOpen by rememberSaveable { mutableStateOf(false) }
    val toast = rememberToastState()
    LoadFailureToast(loadState, toast)
    Box(modifier = Modifier.fillMaxSize()) {
        NoPurifierContent(onAdd = { addSheetOpen = true })
        PloCareToastHost(
            state = toast,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp),
        )
    }
    if (addSheetOpen) {
        AddPurifierSheet(onDismiss = { addSheetOpen = false }, adder = onAddPurifier)
    }
}

// Figma 01 대시보드(미등록) (459:1812)
@Composable
private fun NoPurifierContent(onAdd: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, top = 160.dp, end = 16.dp, bottom = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(32.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(colors.Primary.copy(alpha = 0.1f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_format_color_reset),
                    contentDescription = null,
                    tint = colors.Primary.copy(alpha = 0.7f),
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = "등록된 정수기가 없습니다.",
                    style = typography.titleLarge,
                    color = colors.Black60Body,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = "정수기를 등록하고 필터를 관리해보세요",
                    style = typography.bodyLarge,
                    color = colors.Black60Body,
                    textAlign = TextAlign.Center,
                )
            }
        }
        // Figma button/medium with 40dp side padding (459:2020)
        PloCareButton(
            text = "정수기 추가",
            onClick = onAdd,
            modifier = Modifier.widthIn(min = 153.dp),
        )
    }
}

// Figma 01 대시보드 list layout (349:1675), switch sheet (349:1893), banner (380:2209)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun PurifierDashboard(
    devices: List<PurifierDevice>,
    snapshot: DashboardSnapshot,
    now: Instant,
    onSelectDevice: (String) -> Unit,
    onRefreshTelemetry: suspend () -> Unit,
    onRequestReplacement: (filterIds: List<String>) -> Unit,
    onOpenDeviceSettings: () -> Unit,
    onRemoveDevice: (String) -> Unit,
    onRenameDevice: (String) -> Unit,
    onOpenAddSheet: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val selected = snapshot.device
    var isRefreshing by remember { mutableStateOf(false) }
    var switcherOpen by rememberSaveable { mutableStateOf(false) }
    var pendingRemoveId by rememberSaveable { mutableStateOf<String?>(null) }
    var exitForecastOpen by rememberSaveable { mutableStateOf(false) }

    // The banner stays while its filter is due; it no longer closes by itself (user decision 2026-12-04).
    val banner = remember(snapshot) { replacementBanner(snapshot) }
    // Keeps the last banner on screen while its exit animation runs.
    var lastBanner by remember { mutableStateOf(banner) }
    if (banner != null) lastBanner = banner

    // Back on the Dashboard opens the replacement-forecast modal (74:298) before leaving the app
    // (user decision 2026-12-04). Platforms without an app exit keep their default Back.
    val exitApp = rememberAppExit()
    val forecast = remember(snapshot) { replacementForecast(snapshot) }
    BackHandler(enabled = exitApp != null && forecast != null && !switcherOpen) { exitForecastOpen = true }
    BackHandler(enabled = switcherOpen) { switcherOpen = false }

    Box(modifier = Modifier.fillMaxSize()) {
        PullToRefreshBox(
            isRefreshing = isRefreshing,
            onRefresh = {
                scope.launch {
                    isRefreshing = true
                    delay(350)
                    try {
                        onRefreshTelemetry()
                    } finally {
                        isRefreshing = false
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                // Hide the dashboard from screen readers while the switch sheet covers it.
                .then(if (switcherOpen) Modifier.clearAndSetSemantics {} else Modifier),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
            ) {
                AnimatedVisibility(
                    visible = banner != null,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    lastBanner?.let { copy ->
                        ReplacementBanner(
                            copy = copy,
                            // Tapping leads to the purchase/replacement choice for that filter.
                            onOpen = { onRequestReplacement(listOf(copy.filterId)) },
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                        )
                    }
                }

                DashboardHeader(
                    device = selected,
                    filterCount = snapshot.filters.size,
                    // Without a sensor there is nothing to receive.
                    syncText = if (selected.hasRegisteredSensor) syncLabel(now - selected.lastTelemetryAt) else null,
                    onOpenSwitcher = { switcherOpen = true },
                    onOpenDeviceSettings = onOpenDeviceSettings,
                )

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, top = 12.dp, end = 12.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    sensorCheckMessage(selected)?.let { message ->
                        SensorCheckCard(message = message, onOpen = onOpenDeviceSettings)
                    }
                    snapshot.filters.forEach { filter ->
                        FilterGaugeCard(
                            filter = filter,
                            today = snapshot.today,
                            onReplace = { onRequestReplacement(listOf(filter.id)) },
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = switcherOpen,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.2f))
                    .clickable(
                        interactionSource = null,
                        indication = null,
                        onClickLabel = "닫기",
                        onClick = { switcherOpen = false },
                    ),
            )
        }
        AnimatedVisibility(
            visible = switcherOpen,
            enter = slideInVertically { -it },
            exit = slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            PurifierSwitchSheet(
                devices = devices,
                selectedId = selected.id,
                onSelect = { id ->
                    onSelectDevice(id)
                    switcherOpen = false
                },
                onRename = onRenameDevice,
                onRemove = { id -> pendingRemoveId = id },
                onAdd = {
                    switcherOpen = false
                    onOpenAddSheet()
                },
            )
        }
    }

    pendingRemoveId?.let { id ->
        // Remove confirmation modal (360:3990)
        PloCareConfirmDialog(
            title = "정수기를 제거합니다",
            message = "정수기 데이터가 지워지고 진행 중인 방문 예약도\n취소돼요. 되돌릴 수 없어요. 삭제하시겠습니까?",
            confirmText = "삭제",
            confirmVariant = PloCareButtonVariant.Danger,
            onDismiss = { pendingRemoveId = null },
            onConfirm = {
                pendingRemoveId = null
                switcherOpen = false
                onRemoveDevice(id)
            },
        )
    }

    if (exitForecastOpen && exitApp != null && forecast != null) {
        ReplacementForecastDialog(
            copy = forecast,
            onDismiss = { exitForecastOpen = false },
            onExitApp = {
                exitForecastOpen = false
                exitApp()
            },
            onReplace = {
                exitForecastOpen = false
                onRequestReplacement(listOf(forecast.filterId))
            },
        )
    }
}

@Composable
private fun ReplacementBanner(
    copy: ReplacementBannerCopy,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(12.dp)
    // Figma 380:2209 gradient start #437DFF is outside the palette; it is used only by this banner.
    val brush = Brush.horizontalGradient(listOf(Color(0xFF437DFF), colors.GradientMain))
    val lineStyle = typography.labelMidMedium.copy(fontSize = 13.sp, lineHeight = 16.sp, letterSpacing = 0.sp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .dropShadow(shape = shape, shadow = Shadow(radius = 24.dp, color = Color.Black.copy(alpha = 0.05f)))
            .clip(shape)
            .background(brush, shape)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(
            modifier = Modifier
                .size(width = 46.dp, height = 44.dp)
                .background(colors.White.copy(alpha = 0.2f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_notifications_active),
                contentDescription = null,
                tint = colors.White,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text(
                    text = copy.filterLabel,
                    style = typography.gnbLabel.copy(fontWeight = FontWeight.Normal, lineHeight = 22.sp, letterSpacing = (-0.39).sp),
                    color = colors.PrimaryTint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .background(colors.Black0Surface.copy(alpha = 0.1f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp),
                ) {
                    Text(
                        text = "교체 예정 알림",
                        style = typography.gnbLabel.copy(fontWeight = FontWeight.Normal, lineHeight = 22.sp, letterSpacing = (-0.39).sp),
                        color = colors.White.copy(alpha = 0.9f),
                    )
                }
            }
            Text(
                text = copy.headline,
                style = typography.labelLarge,
                color = colors.White,
                modifier = Modifier.semantics { heading() },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                copy.remainingLabel?.let { Text(text = it, style = lineStyle, color = colors.White) }
                Text(text = copy.purchaseHint, style = lineStyle, color = colors.White)
            }
        }
    }
}

/** Asks to check the sensor's attachment; Figma has no frame for it. Tinted, not filled, to stay below the banner. */
@Composable
private fun SensorCheckCard(message: String, onOpen: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(colors.PrimaryContainerLight, shape)
            .border(1.dp, colors.GradientSecondary, shape)
            .clickable(role = Role.Button, onClickLabel = "정수기 설정 열기", onClick = onOpen)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_info),
            contentDescription = null,
            tint = colors.Primary,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = SENSOR_CHECK_TITLE, style = typography.bodyLarge, color = colors.TextMain)
            Text(text = message, style = typography.bodyMid, color = colors.Black60Body)
        }
        Icon(
            painter = painterResource(Res.drawable.ic_chevron_forward),
            contentDescription = null,
            tint = colors.Black50Muted,
        )
    }
}

@Composable
private fun DashboardHeader(
    device: PurifierDevice,
    filterCount: Int,
    syncText: String?,
    onOpenSwitcher: () -> Unit,
    onOpenDeviceSettings: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val pillShape = RoundedCornerShape(100.dp)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClickLabel = "정수기 전환", onClick = onOpenSwitcher),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = device.nickname,
                    style = typography.headSmall,
                    color = colors.TextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .semantics { heading() },
                )
                Icon(
                    painter = painterResource(Res.drawable.ic_unfold_more),
                    contentDescription = null,
                    tint = colors.TextMain,
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Figma shows only `연결됨` (349:1886). A not-connected default screen will come from the
                // designer; until then the badge stays fixed (2026-11-20 user decision).
                if (device.hasRegisteredSensor) {
                    HeaderChip(text = "연결됨", color = colors.Primary, showDot = true)
                } else {
                    HeaderChip(text = NO_SENSOR_LABEL, color = colors.Black50Muted)
                }
                HeaderChip(text = "${filterCount}개 필터", color = colors.Primary)
                if (syncText != null) {
                    Text(
                        text = syncText,
                        style = chipTextStyle(),
                        color = colors.Black50Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .dropShadow(
                    shape = pillShape,
                    shadow = Shadow(radius = 24.dp, color = Color.Black.copy(alpha = 0.04f), offset = DpOffset(0.dp, 4.dp)),
                )
                .clip(pillShape)
                .background(colors.White, pillShape)
                .clickable(role = Role.Button, onClick = onOpenDeviceSettings)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "설정",
                style = typography.bodyLarge.copy(fontWeight = FontWeight.Normal),
                color = colors.Black60Body,
            )
        }
    }
}

@Composable
internal fun chipTextStyle() = PloCareTheme.typography.gnbLabel.copy(
    fontWeight = FontWeight.Normal,
    lineHeight = 22.sp,
    letterSpacing = (-0.39).sp,
)

@Composable
internal fun HeaderChip(
    text: String,
    color: Color,
    showDot: Boolean = false,
) {
    Row(
        modifier = Modifier
            .heightIn(min = 22.dp)
            .background(PloCareColor.Black10, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showDot) {
            Box(modifier = Modifier.size(6.dp).background(color, CircleShape))
        }
        Text(text = text, style = chipTextStyle(), color = color, maxLines = 1)
    }
}

@Composable
private fun FilterGaugeCard(
    filter: FilterSnapshot,
    today: LocalDate,
    onReplace: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val urgent = filter.showReplacementRequest
    val title = filterTitle(filter)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.White, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = typography.labelMidMedium,
                        color = colors.TextMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (urgent) {
                        Icon(
                            painter = painterResource(Res.drawable.ic_error),
                            contentDescription = "교체 임박",
                            tint = colors.Primary,
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = usageOverRated(filter, today),
                        style = typography.labelSmall,
                        color = colors.Black50Muted,
                        maxLines = 1,
                    )
                    Box(
                        modifier = Modifier
                            .heightIn(min = 20.dp)
                            .background(
                                if (urgent) colors.StatusAlertContainer else colors.Black10,
                                RoundedCornerShape(4.dp),
                            )
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = usagePercentLabel(filter),
                            style = typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (urgent) colors.StatusAlert else colors.Primary,
                        )
                    }
                }
            }
            FilterGauge(filter = filter)
        }
        ReplaceButton(title = title, urgent = urgent, onClick = onReplace)
    }
}

@Composable
private fun FilterGauge(filter: FilterSnapshot) {
    val colors = PloCareColor
    val filled = gaugeFilledCells(filter.exhaustionPercent)
    val filterColor = colors.filterTypeColor(filter.filterType)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp)
            .clearAndSetSemantics {
                progressBarRangeInfo = ProgressBarRangeInfo(filled / GAUGE_CELL_COUNT.toFloat(), 0f..1f)
            },
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        repeat(GAUGE_CELL_COUNT) { index ->
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize()
                    .background(
                        if (index < filled) filterColor.copy(alpha = gaugeCellAlpha(index)) else colors.Black0Surface,
                        RoundedCornerShape(4.dp),
                    ),
            )
        }
    }
}

@Composable
private fun ReplaceButton(
    title: String,
    urgent: Boolean,
    onClick: () -> Unit,
) {
    val colors = PloCareColor
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(45.dp)
            .dropShadow(
                shape = CircleShape,
                shadow = Shadow(radius = 24.dp, color = Color.Black.copy(alpha = 0.03f), offset = DpOffset(0.dp, 4.dp)),
            )
            .clip(CircleShape)
            .background(if (urgent) colors.Primary else colors.Black0Surface, CircleShape)
            .then(if (urgent) Modifier else Modifier.border(1.dp, colors.Black10, CircleShape))
            .semantics { contentDescription = "$title 교체" }
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "교체",
            style = PloCareTheme.typography.labelSmall,
            color = if (urgent) colors.White else colors.Black60Body,
            modifier = Modifier.clearAndSetSemantics {},
        )
    }
}

@Composable
private fun PurifierSwitchSheet(
    devices: List<PurifierDevice>,
    selectedId: String,
    onSelect: (String) -> Unit,
    onRename: (String) -> Unit,
    onRemove: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(bottomStart = 16.dp, bottomEnd = 16.dp)
    val rowShape = RoundedCornerShape(12.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.White, shape)
            .border(1.dp, colors.Black10, shape)
            // Absorb taps on the sheet's padding so they do not reach the scrim behind it.
            .pointerInput(Unit) { detectTapGestures() }
            .padding(start = 20.dp, top = 24.dp, end = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            devices.forEach { device ->
                val isSelected = device.id == selectedId
                val model = device.modelCode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(rowShape)
                        .background(colors.Black0Surface),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .selectable(selected = isSelected, role = Role.RadioButton) { onSelect(device.id) }
                            .padding(start = 18.dp, top = 16.dp, bottom = 16.dp, end = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PloCareCheckMark(checked = isSelected, uncheckedStyle = PloCareCheckboxStyle.OutlineEmpty)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = device.nickname,
                                style = typography.bodyLarge,
                                color = colors.TextMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (model.isNotEmpty()) {
                                Text(
                                    text = model,
                                    style = typography.labelMidMedium,
                                    color = colors.Black50Muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    SwitchRowAction(Res.drawable.ic_edit, "${device.nickname} 이름 변경") { onRename(device.id) }
                    SwitchRowAction(
                        icon = Res.drawable.ic_delete,
                        description = "${device.nickname} 제거",
                        modifier = Modifier.padding(end = 4.dp),
                    ) { onRemove(device.id) }
                }
            }
        }
        // Add row (358:3194)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(rowShape)
                .background(colors.Black0Surface)
                .border(1.dp, colors.Black10, rowShape)
                .clickable(role = Role.Button, onClick = onAdd)
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_add),
                contentDescription = null,
                tint = colors.Black60Body,
            )
            Text(text = "정수기 추가", style = typography.bodyLarge, color = colors.Black60Body)
        }
        // Handle (349:1894): 58x5 bar 8dp into a 34dp frame
        Box(
            modifier = Modifier.fillMaxWidth().height(34.dp),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 8.dp)
                    .width(58.dp)
                    .height(5.dp)
                    .background(colors.Black10, RoundedCornerShape(100.dp)),
            )
        }
    }
}

/** The draft has only the delete icon; the rename icon beside it is in-house. */
@Composable
private fun SwitchRowAction(
    icon: DrawableResource,
    description: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painter = painterResource(icon), contentDescription = description, tint = PloCareColor.Black60Body)
    }
}

/** No Figma frame; it takes the add sheet's layout. A failure stays in the sheet with the typed name. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RenamePurifierSheet(
    currentName: String,
    onDismiss: () -> Unit,
    /** Returns a message when the name was not changed. */
    onRename: suspend (name: String) -> String?,
    onRenamed: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf(currentName) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }

    PloCareBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, top = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Text(
                text = "정수기 이름을 바꿉니다",
                style = typography.titleLarge,
                color = colors.TextMain,
                modifier = Modifier.semantics { heading() },
            )
            SheetField(label = "정수기 이름") {
                PloCareTextField(
                    value = name,
                    onValueChange = { name = it.take(PURIFIER_NAME_LIMIT) },
                    placeholder = "예: 주방 정수기",
                )
                failure?.let {
                    Text(
                        text = it,
                        style = typography.labelMidMedium,
                        color = colors.StatusAlert,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PloCareButton(
                    text = "취소",
                    onClick = onDismiss,
                    variant = PloCareButtonVariant.Secondary,
                    enabled = !busy,
                    modifier = Modifier.weight(1f),
                )
                PloCareButton(
                    text = "저장",
                    onClick = {
                        if (name.trim() == currentName) {
                            onDismiss()
                        } else {
                            busy = true
                            scope.launch {
                                failure = onRename(name)
                                busy = false
                                if (failure == null) onRenamed()
                            }
                        }
                    },
                    enabled = !busy && name.isNotBlank(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** Replacement-forecast modal (74:298), opened by Back on the Dashboard; `앱 나가기` leaves the app. */
@Composable
internal fun ReplacementForecastDialog(
    copy: ReplacementForecastCopy,
    onDismiss: () -> Unit,
    onExitApp: () -> Unit,
    onReplace: () -> Unit,
) {
    // The platform default dialog width is narrower than the Figma 340dp card.
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ReplacementForecastCard(
            copy = copy,
            onDismiss = onDismiss,
            onExitApp = onExitApp,
            onReplace = onReplace,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
internal fun ReplacementForecastCard(
    copy: ReplacementForecastCopy,
    onDismiss: () -> Unit,
    onExitApp: () -> Unit,
    onReplace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val lines = listOfNotNull(copy.purchaseLine, copy.companionLine)

    Box(
        modifier = modifier
            .widthIn(max = 340.dp)
            .fillMaxWidth()
            .background(colors.White, RoundedCornerShape(16.dp)),
    ) {
        Column(
            modifier = Modifier.padding(start = 20.dp, top = 32.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = copy.headline,
                    style = typography.titleLarge,
                    color = colors.TextMain,
                    // Keep the headline clear of the close button.
                    modifier = Modifier.padding(end = 32.dp).semantics { heading() },
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    copy.chips.forEach { chip ->
                        Text(
                            text = chip,
                            style = typography.labelMidMedium,
                            color = colors.Black60Body,
                            modifier = Modifier
                                .background(colors.Black0Surface, RoundedCornerShape(4.dp))
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.Black0Surface, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                lines.forEach { line ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.size(8.dp), contentAlignment = Alignment.Center) {
                            Box(modifier = Modifier.size(4.dp).background(colors.Primary, CircleShape))
                        }
                        Text(
                            text = line,
                            style = typography.labelMidMedium,
                            color = colors.TextMain,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PloCareButton(
                    text = "앱 나가기",
                    onClick = onExitApp,
                    variant = PloCareButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
                PloCareButton(
                    text = "교체하기",
                    onClick = onReplace,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        // Figma places the 24dp close icon 21dp from the top and 20dp from the end; the 48dp touch
        // target is centered on it.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 9.dp, end = 8.dp)
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(Res.drawable.ic_close),
                contentDescription = "닫기",
                tint = colors.TextMain,
            )
        }
    }
}

// Add purifier sheet (247:6104). With [adder] the settings wizard registers the purifier, and one searchable list
// replaces the maker and model selects. On sample data [adder] is null and confirming only closes the sheet.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddPurifierSheet(onDismiss: () -> Unit, adder: PurifierAdder? = null) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    var name by rememberSaveable { mutableStateOf("") }
    var makerGroup by rememberSaveable { mutableStateOf(MakerGroup.MAJOR) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var model by remember { mutableStateOf<PurifierModelCatalogEntry?>(null) }

    PloCareBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, top = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (picking) "모델을 골라 주세요" else "정수기를 추가합니다",
                    style = typography.titleLarge,
                    color = colors.TextMain,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = if (picking) "정수기 라벨에 적힌 모델 코드와 같은 것을 골라 주세요" else "모델 및 필터를 확인해주세요",
                    style = typography.labelMidMedium,
                    color = colors.GrayChateau,
                )
            }
            if (picking && adder != null) {
                ModelPicker(
                    catalog = adder.catalog,
                    selectedId = model?.id,
                    onSelect = {
                        model = it
                        picking = false
                    },
                    missingAction = "다음 화면에서 라벨을 찍거나 직접 등록",
                    onMissing = {
                        model = null
                        picking = false
                    },
                )
                PloCareButton(
                    text = "이전",
                    onClick = { picking = false },
                    variant = PloCareButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
                return@Column
            }
            Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                SheetField(label = "정수기 이름") {
                    PloCareTextField(
                        value = name,
                        onValueChange = { name = it.take(PURIFIER_NAME_LIMIT) },
                        placeholder = if (adder != null) "예) 주방 정수기" else "",
                    )
                }
                if (adder != null) {
                    SheetField(label = "모델") {
                        SelectField(
                            label = "모델",
                            value = model?.let { "${it.modelName} • ${it.modelCode}" },
                            placeholder = "모델을 선택해주세요",
                            onClick = { picking = true },
                        )
                        Text(
                            text = "잘 모르면 비워 두세요 • 다음 화면에서 모델 라벨을 찍으면 자동 선택돼요",
                            style = typography.labelMid,
                            color = colors.GradientMain,
                        )
                    }
                } else {
                    SheetField(label = "제조사 구분") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            MakerGroup.entries.forEach { group ->
                                PloCareChip(
                                    text = group.label,
                                    selected = group == makerGroup,
                                    onClick = { makerGroup = group },
                                )
                            }
                        }
                    }
                    SheetField(label = "제조사") {
                        SelectField(label = "제조사")
                    }
                    SheetField(label = "모델명") {
                        SelectField(label = "모델명")
                        Text(
                            text = "정수기 옆면•뒷면 모델 라벨의 QR•바코드를 찍으면 자동 선택돼요",
                            style = typography.labelMid,
                            color = colors.GradientMain,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PloCareButton(
                    text = "취소",
                    onClick = onDismiss,
                    variant = PloCareButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
                PloCareButton(
                    text = "정수기 추가",
                    onClick = {
                        onDismiss()
                        adder?.onAdd?.invoke(name.trim(), model?.modelCode.orEmpty())
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SheetField(
    label: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(text = label, style = PloCareTheme.typography.labelMid, color = PloCareColor.TextMain)
        content()
    }
}

/** Figma select box (247:6159): 48dp surface with a trailing chevron. */
@Composable
private fun SelectField(label: String, value: String? = null, placeholder: String = "", onClick: () -> Unit = {}) {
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
        Icon(
            painter = painterResource(Res.drawable.ic_chevron_down),
            contentDescription = null,
            tint = colors.TextMain,
        )
    }
}

