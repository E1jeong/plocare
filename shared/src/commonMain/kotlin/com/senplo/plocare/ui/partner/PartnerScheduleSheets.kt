package com.senplo.plocare.ui.partner

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.senplo.plocare.ui.components.PloCareBottomSheet
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareChip
import com.senplo.plocare.ui.components.PloCareDateCell
import com.senplo.plocare.ui.components.PloCareDateCellState
import com.senplo.plocare.ui.components.PloCareTextField
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_chevron_forward

private val WEEKDAYS = listOf("일", "월", "화", "수", "목", "금", "토")

/** Shared sheet body: title, subtitle, content, and `취소` beside the confirming button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScheduleSheet(
    title: String,
    subtitle: String,
    confirmText: String,
    confirmEnabled: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val typography = PloCareTheme.typography
    PloCareBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = title,
                    style = typography.titleLarge,
                    color = PloCareColor.TextMain,
                    modifier = Modifier.semantics { heading() },
                )
                Text(text = subtitle, style = typography.labelMidMedium, color = PloCareColor.GrayChateau)
            }
            content()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PloCareButton(
                    text = "취소",
                    onClick = onDismiss,
                    variant = PloCareButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
                PloCareButton(
                    text = confirmText,
                    onClick = onConfirm,
                    enabled = confirmEnabled,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(text = text, style = PloCareTheme.typography.labelMid, color = PloCareColor.TextMain)
}

@Composable
private fun <T> ChipGrid(items: List<T>, columns: Int, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { item ->
                    PloCareChip(
                        text = label(item),
                        selected = item == selected,
                        onClick = { onSelect(item) },
                        modifier = Modifier.weight(1f),
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** Month with previous/next arrows (524:1897, 542:2240); a null action disables its arrow. */
@Composable
internal fun PartnerMonthHeader(month: LocalDate, onPrevious: (() -> Unit)?, onNext: (() -> Unit)?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MonthArrow("이전 달", onPrevious, Modifier.rotate(180f))
        PartnerSectionHeading(monthTitle(month))
        MonthArrow("다음 달", onNext)
    }
}

@Composable
private fun MonthArrow(description: String, onClick: (() -> Unit)?, iconModifier: Modifier = Modifier) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = onClick != null, role = Role.Button, onClick = { onClick?.invoke() }),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(Res.drawable.ic_chevron_forward),
            contentDescription = description,
            tint = if (onClick == null) PloCareColor.Black30 else PloCareColor.TextMain,
            modifier = iconModifier,
        )
    }
}

/**
 * `휴무일 추가` (524:1897). Opens with the current days off selected, so a day can also be taken back; confirming
 * saves the whole selection. Today and earlier cannot be chosen.
 */
@Composable
internal fun DayOffSheet(
    today: LocalDate,
    daysOff: List<LocalDate>,
    onDismiss: () -> Unit,
    onConfirm: (List<LocalDate>) -> Unit,
) {
    val typography = PloCareTheme.typography
    var selected by remember { mutableStateOf(daysOff.toSet()) }
    val firstMonth = firstOfMonth(today)
    var month by remember { mutableStateOf(firstMonth) }

    ScheduleSheet(
        title = "휴무일 추가",
        subtitle = "고른 날에는 새 방문이 배정되지 않아요",
        confirmText = "추가",
        confirmEnabled = selected != daysOff.toSet(),
        onConfirm = { onConfirm(selected.sorted()) },
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PartnerMonthHeader(
                month = month,
                onPrevious = { month = addMonths(month, -1) }.takeIf { month > firstMonth },
                onNext = { month = addMonths(month, 1) },
            )
            Row {
                WEEKDAYS.forEach { weekday ->
                    Text(
                        text = weekday,
                        style = typography.labelMidMedium,
                        color = PloCareColor.Black50Muted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            calendarWeeks(month).forEach { week ->
                Row {
                    week.forEach { day ->
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            if (day != null) {
                                PloCareDateCell(
                                    dayText = day.day.toString(),
                                    state = when {
                                        day <= today -> PloCareDateCellState.Disabled
                                        day in selected -> PloCareDateCellState.Selected
                                        else -> PloCareDateCellState.Active
                                    },
                                    onClick = { selected = if (day in selected) selected - day else selected + day },
                                    modifier = Modifier
                                        .size(44.dp)
                                        .semantics { contentDescription = dayOffLabel(day) },
                                )
                            }
                        }
                    }
                }
            }
        }
        Text(text = dayOffSummary(selected), style = typography.labelMidMedium, color = PloCareColor.GradientMain)
    }
}

/** `도착 시간 입력` (542:2486), after the technician agreed on a time by phone. */
@Composable
internal fun ArrivalTimeSheet(visit: PartnerVisitFixture, onDismiss: () -> Unit, onConfirm: (LocalTime) -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val choices = remember(visit.preferredPeriod) { arrivalTimeChoices(visit.preferredPeriod) }
    var picked by remember { mutableStateOf(LocalTime.parse(visit.time).takeIf { it in choices }) }
    var typing by rememberSaveable { mutableStateOf(false) }
    var typed by rememberSaveable { mutableStateOf("") }
    val time = if (typing) parseArrivalTime(typed) else picked

    ScheduleSheet(
        title = "도착 시간 입력",
        subtitle = arrivalSheetSubtitle(visit),
        confirmText = "시간 확정",
        confirmEnabled = time != null,
        onConfirm = { time?.let(onConfirm) },
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("통화로 정한 도착 시간")
            ChipGrid(
                items = choices,
                columns = 3,
                selected = picked.takeIf { !typing },
                label = ::arrivalChipLabel,
                onSelect = {
                    picked = it
                    typing = false
                },
            )
            if (typing) {
                PloCareTextField(
                    value = typed,
                    onValueChange = { text -> typed = text.filter { it.isDigit() }.take(4) },
                    placeholder = "24시간제 숫자로 입력 (예: 1430)",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            } else {
                Text(
                    text = "다른 시간 직접 입력",
                    style = typography.labelMidMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.Primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button) { typing = true }
                        .padding(vertical = 8.dp),
                )
            }
        }
        Text(
            text = if (time == null) {
                "시간을 정하면 고객에게 도착 예정 알림이 가요"
            } else {
                "확정하면 고객에게 “${arrivalTimeLabel(time)} 도착 예정” 알림이 가요"
            },
            style = typography.labelMidMedium,
            color = colors.Black50Muted,
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.Black0Surface, RoundedCornerShape(8.dp))
                .padding(12.dp),
        )
    }
}

/** `다른 날짜 제안` (542:2455), when none of the customer's dates fit. */
@Composable
internal fun ProposeDateSheet(
    request: PartnerVisitRequest,
    daysOff: List<LocalDate>,
    onDismiss: () -> Unit,
    onConfirm: (VisitProposal) -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val dates = remember(request, daysOff) { proposalDates(request, daysOff) }
    var date by remember { mutableStateOf(request.proposal?.date?.takeIf { it in dates }) }
    var period by rememberSaveable { mutableStateOf(request.proposal?.period) }
    var message by rememberSaveable { mutableStateOf(request.proposal?.message.orEmpty()) }

    ScheduleSheet(
        title = "다른 날짜 제안",
        subtitle = "${request.maskedName} • ${request.address}",
        confirmText = "제안 보내기",
        confirmEnabled = date != null && period != null,
        onConfirm = {
            val chosenDate = date
            val chosenPeriod = period
            if (chosenDate != null && chosenPeriod != null) {
                onConfirm(VisitProposal(chosenDate, chosenPeriod, message.trim()))
            }
        },
        onDismiss = onDismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.Black0Surface, RoundedCornerShape(8.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(text = "고객 희망", style = typography.labelSmall, color = colors.Black50Muted)
            Text(
                text = request.options.joinToString(" • ", transform = ::shortDateOptionLabel),
                style = typography.labelMidMedium,
                color = colors.Black60Body,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("제안할 날짜")
            ChipGrid(items = dates, columns = 3, selected = date, label = ::shortDateLabel, onSelect = { date = it })
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("시간대")
            ChipGrid(items = listOf("오전", "오후"), columns = 2, selected = period, label = { it }, onSelect = { period = it })
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SheetLabel("고객에게 남길 말 (선택)")
            PloCareTextField(
                value = message,
                onValueChange = { message = it.take(PROPOSAL_MESSAGE_MAX_LENGTH) },
                placeholder = "예) 그 주는 일정이 꽉 차서 다음 주로 제안드려요",
                singleLine = false,
                minHeightDp = 96,
            )
        }
        Text(text = "고객이 수락하면 방문이 확정돼요", style = typography.labelMidMedium, color = colors.GradientMain)
    }
}
