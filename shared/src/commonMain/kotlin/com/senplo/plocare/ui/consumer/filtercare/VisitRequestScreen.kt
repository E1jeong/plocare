package com.senplo.plocare.ui.consumer.filtercare

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.senplo.plocare.domain.filter.DashboardSnapshot
import com.senplo.plocare.network.serverToday
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareCheckMark
import com.senplo.plocare.ui.components.PloCareConfirmDialog
import com.senplo.plocare.ui.components.PloCareDateCell
import com.senplo.plocare.ui.components.PloCareDateCellState
import com.senplo.plocare.ui.components.PloCareToastHost
import com.senplo.plocare.ui.components.koreanWeekdays
import com.senplo.plocare.ui.components.rememberToastState
import com.senplo.plocare.ui.consumer.RemoteState
import com.senplo.plocare.ui.consumer.mypage.ContactAddressDraft
import com.senplo.plocare.ui.consumer.valueOrNull
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_back
import plocare.shared.generated.resources.ic_check
import plocare.shared.generated.resources.ic_chevron_forward
import plocare.shared.generated.resources.ic_verified_user

// Figma 08 방문 케어 예약 (114:591)
@Composable
internal fun VisitRequestScreen(
    snapshot: DashboardSnapshot,
    preselectedFilterIds: List<String>,
    contact: RemoteState<ContactAddressDraft?>,
    /** Without a server the request stays a local preview with a sample contact. */
    isSample: Boolean,
    onBack: () -> Unit,
    onRequest: suspend (VisitRequestDraft) -> VisitRequestResult,
    onSubmitted: () -> Unit,
    onChangeAddress: () -> Unit,
    /** Opens the list with the visit that is already open. */
    onOpenVisits: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val savedContact = contact.valueOrNull
    val visitContact = if (savedContact != null || isSample) visitContact(savedContact) else null
    val scope = rememberCoroutineScope()
    val toast = rememberToastState()
    val today = remember { serverToday() }
    val calendarDays = remember(today) { visitCalendarDays(today) }
    val initialSelected = remember(preselectedFilterIds, snapshot.filters) {
        preselectedFilterIds.filter { id -> snapshot.filters.any { it.id == id } }
            .ifEmpty { snapshot.filters.filter { it.showReplacementRequest }.map { it.id } }
    }

    var selectedFilterIds by rememberSaveable { mutableStateOf(initialSelected) }
    var preferences by rememberSaveable(stateSaver = VisitPreferencesSaver) { mutableStateOf(emptyList()) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var alreadyOpen by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    // A filter that was replaced meanwhile is no longer in the list.
    val currentIds = selectedFilterIds.filter { id -> snapshot.filters.any { it.id == id } }
    val canSubmit = !busy && currentIds.isNotEmpty() && preferences.isNotEmpty()

    fun submit(contact: VisitContact) {
        busy = true
        scope.launch {
            val result = onRequest(
                VisitRequestDraft(
                    contact = contact.phoneMasked,
                    address = "${contact.address} ${contact.addressDetail}".trim(),
                    selectedFilterIds = currentIds.toSet(),
                    preferences = preferences,
                ),
            )
            busy = false
            when (result) {
                VisitRequestResult.Sent -> submitted = true
                VisitRequestResult.AlreadyOpen -> alreadyOpen = true
                VisitRequestResult.ContactRequired -> onChangeAddress()
                VisitRequestResult.FiltersChanged -> toast.show("필터 정보가 바뀌었어요. 교체할 필터를 다시 골라 주세요.")
                is VisitRequestResult.Failed -> toast.show(result.message)
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.Background).statusBarsPadding()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header (114:594)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onBack)
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painter = painterResource(Res.drawable.ic_back), contentDescription = "뒤로", tint = colors.TextMain)
                    Text(
                        text = "방문 케어 예약",
                        style = typography.titleLarge,
                        color = colors.TextMain,
                        modifier = Modifier.semantics { heading() },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                if (visitContact == null) {
                    MissingContactCard(contact, onOpenContact = onChangeAddress)
                } else {
                    AddressCard(contact = visitContact, onChangeAddress = onChangeAddress)
                }
                FilterChipsField(
                    snapshot = snapshot,
                    selectedIds = currentIds,
                    onToggle = { id ->
                        selectedFilterIds = if (id in currentIds) currentIds - id else currentIds + id
                    },
                )
                VisitDateCard(
                    today = today,
                    days = calendarDays,
                    preferences = preferences,
                    onToggleDate = { date -> preferences = toggleVisitDate(preferences, date) },
                    onWindowChange = { date, window ->
                        preferences = preferences.map { if (it.date == date) it.copy(window = window) else it }
                    },
                )
            }

            // Bottom action (114:1310)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 16.dp),
            ) {
                PloCareButton(
                    text = if (visitContact == null) "연락처 • 주소 등록하기" else "방문 요청 보내기",
                    onClick = { if (visitContact == null) onChangeAddress() else submit(visitContact) },
                    size = PloCareButtonSize.Large,
                    enabled = if (visitContact == null) contact != RemoteState.Loading else canSubmit,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        PloCareToastHost(
            state = toast,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 100.dp),
        )
    }

    if (submitted) {
        VisitSubmittedDialog(
            isSample = isSample,
            onConfirm = {
                submitted = false
                onSubmitted()
            },
        )
    }
    if (alreadyOpen) {
        PloCareConfirmDialog(
            title = "이미 진행 중인 예약이 있어요",
            message = "한 정수기에는 방문 예약을 하나만 할 수 있어요.\n날짜를 바꾸려면 예약을 취소하고 다시 요청해 주세요",
            dismissText = "닫기",
            confirmText = "예약 보기",
            onDismiss = { alreadyOpen = false },
            onConfirm = {
                alreadyOpen = false
                onOpenVisits()
            },
        )
    }
}

/** A visit needs a saved phone number and address; the form below stays usable meanwhile. */
@Composable
private fun MissingContactCard(contact: RemoteState<ContactAddressDraft?>, onOpenContact: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(colors.White, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = when (contact) {
                RemoteState.Loading -> "연락처와 주소를 불러오고 있어요"
                is RemoteState.Failed -> contact.message
                is RemoteState.Ready -> "방문할 주소와 연락처를 등록해 주세요"
            },
            style = typography.labelMidMedium,
            color = colors.TextMain,
        )
        if (contact != RemoteState.Loading) {
            PloCareButton(
                text = if (contact is RemoteState.Failed) "다시 불러오기" else "연락처 • 주소 등록",
                onClick = onOpenContact,
                size = PloCareButtonSize.Small,
            )
        }
    }
}

@Composable
private fun AddressCard(contact: VisitContact, onChangeAddress: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(colors.White, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = contact.address, style = typography.labelMidMedium, color = colors.TextMain)
                Text(
                    text = listOf(contact.addressDetail, contact.phoneMasked).filter { it.isNotBlank() }.joinToString(" • "),
                    style = typography.labelSmall,
                    color = colors.Black50Muted,
                )
            }
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClickLabel = "연락처•주소 변경", onClick = onChangeAddress)
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "마이페이지",
                    style = typography.gnbLabel.copy(fontWeight = FontWeight.Bold, lineHeight = 22.sp, letterSpacing = (-0.39).sp),
                    color = colors.Primary,
                )
                Icon(
                    painter = painterResource(Res.drawable.ic_chevron_forward),
                    contentDescription = null,
                    tint = colors.Primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        // Safe-number notice (114:1334)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.Black0Surface, RoundedCornerShape(8.dp))
                .padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painter = painterResource(Res.drawable.ic_verified_user), contentDescription = null, tint = colors.Primary)
            Text(text = "기사님께는 안심번호로만 전달돼요", style = typography.labelMidMedium, color = colors.Primary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterChipsField(
    snapshot: DashboardSnapshot,
    selectedIds: List<String>,
    onToggle: (String) -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val chipShape = RoundedCornerShape(8.dp)
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = "교체할 필터", style = typography.labelMid, color = colors.TextMain)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            snapshot.filters.forEach { filter ->
                val selected = filter.id in selectedIds
                Row(
                    modifier = Modifier
                        .clip(chipShape)
                        .then(
                            if (selected) {
                                Modifier.background(colors.White, chipShape).border(1.dp, colors.Black10, chipShape)
                            } else {
                                Modifier
                            },
                        )
                        .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle(filter.id) })
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selected) {
                        Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(Res.drawable.ic_check),
                                contentDescription = null,
                                tint = colors.GradientMain,
                            )
                        }
                    }
                    Text(
                        text = "${filter.stage}단 ${filter.name}",
                        style = typography.labelMidMedium,
                        color = if (selected) colors.TextMain else colors.Black40Ghost,
                    )
                }
            }
        }
    }
}

@Composable
private fun VisitDateCard(
    today: LocalDate,
    days: List<LocalDate>,
    preferences: List<VisitPreference>,
    onToggleDate: (LocalDate) -> Unit,
    onWindowChange: (LocalDate, VisitTimeWindow) -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography

    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .background(colors.White, RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "방문 날짜 선택",
                style = typography.titleMid.copy(fontWeight = FontWeight.Medium),
                color = colors.TextMain,
                modifier = Modifier.semantics { heading() },
            )
            Text(
                text = "${preferences.size}/$MAX_VISIT_PREFERENCES",
                style = typography.labelMidMedium,
                color = colors.Primary,
            )
        }
        // Figma has English weekdays and no month; the three weeks often reach into the next month.
        Column {
            Text(
                text = visitCalendarTitle(days),
                style = typography.labelLarge,
                color = colors.TextMain,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            Row(modifier = Modifier.fillMaxWidth()) {
                koreanWeekdays.forEach { label ->
                    Box(
                        modifier = Modifier.weight(1f).height(41.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = label, style = typography.bodySmall, color = colors.TextMain)
                    }
                }
            }
            days.chunked(7).forEach { week ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    week.forEach { date ->
                        PloCareDateCell(
                            dayText = visitDayText(date),
                            state = when {
                                preferences.any { it.date == date } -> PloCareDateCellState.Selected
                                isVisitDateSelectable(date, today) -> PloCareDateCellState.Active
                                else -> PloCareDateCellState.Disabled
                            },
                            onClick = { onToggleDate(date) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.Black10)
        Column(
            modifier = Modifier.padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (preferences.isEmpty()) {
                Text(
                    text = "내일부터 1~3일을 골라 주세요. 고른 순서가 희망 순위예요",
                    style = typography.labelMidMedium,
                    color = colors.Black50Muted,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            preferences.forEach { (date, window) ->
                PreferenceRow(
                    date = date,
                    window = window,
                    onRemove = { onToggleDate(date) },
                    onWindowChange = { onWindowChange(date, it) },
                )
            }
        }
    }
}

@Composable
private fun PreferenceRow(
    date: LocalDate,
    window: VisitTimeWindow,
    onRemove: () -> Unit,
    onWindowChange: (VisitTimeWindow) -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val label = visitPreferenceLabel(date)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 34.dp)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .toggleable(value = true, role = Role.Checkbox, onValueChange = { onRemove() }),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PloCareCheckMark(checked = true)
            Text(text = label, style = typography.labelMidMedium, color = colors.TextMain)
        }
        // AM/PM mini tab (114:1404)
        Row(
            modifier = Modifier
                .background(colors.Black0Surface, RoundedCornerShape(8.dp))
                .padding(4.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            VisitTimeWindow.entries.forEach { option ->
                val selected = option == window
                val shape = RoundedCornerShape(8.dp)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .then(
                            if (selected) {
                                Modifier
                                    .background(colors.White, shape)
                                    .border(1.dp, colors.White.copy(alpha = 0.4f), shape)
                            } else {
                                Modifier
                            },
                        )
                        .selectable(selected = selected, role = Role.RadioButton) { onWindowChange(option) }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = option.label,
                        style = typography.labelSmall,
                        color = if (selected) colors.Primary else colors.Black50Muted,
                    )
                }
            }
        }
    }
}

@Composable
private fun VisitSubmittedDialog(isSample: Boolean, onConfirm: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(16.dp)
    // No Figma frame: the dialog reuses the modal styling of 360:3990.
    Dialog(onDismissRequest = onConfirm) {
        Column(
            modifier = Modifier
                .width(320.dp)
                .background(colors.White, shape)
                .border(1.dp, colors.Black10, shape)
                .padding(start = 20.dp, top = 24.dp, end = 24.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = if (isSample) "방문 요청을 앱 세션에 저장했습니다." else "방문 요청을 보냈어요",
                    style = typography.titleLarge,
                    color = colors.TextMain,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = if (isSample) {
                        "로컬 미리보기입니다. 파트너에게 전달되거나 서버에 저장되지 않습니다."
                    } else {
                        "담당자가 확인한 뒤 전화로 방문 시간을 정해요.\n마이페이지 > 예약 • 교체 이력에서 볼 수 있어요"
                    },
                    style = typography.labelMidMedium,
                    color = colors.GrayChateau,
                    textAlign = TextAlign.Center,
                )
            }
            PloCareButton(text = "확인", onClick = onConfirm, modifier = Modifier.fillMaxWidth())
        }
    }
}
