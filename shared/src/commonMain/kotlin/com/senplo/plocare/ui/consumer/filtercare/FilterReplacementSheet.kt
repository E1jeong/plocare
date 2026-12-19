package com.senplo.plocare.ui.consumer.filtercare

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.senplo.plocare.domain.filter.FilterSnapshot
import com.senplo.plocare.ui.components.PloCareBottomSheet
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareCheckMark
import com.senplo.plocare.ui.components.PloCareConfirmDialog
import com.senplo.plocare.ui.components.PloCareMonthCalendar
import com.senplo.plocare.ui.consumer.dashboard.filterTitle
import com.senplo.plocare.ui.consumer.mypage.ProfileValueRow
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate

/**
 * The user picks the filters they replaced, then confirms them by name. A failure stays in the sheet, which shows
 * the purifier's current [filters] again when they changed meanwhile. No Figma frame.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FilterReplacementSheet(
    filters: List<FilterSnapshot>,
    /** Days that the user can choose for these filters. */
    dateRange: (filterIds: List<String>) -> ClosedRange<LocalDate>,
    preselectedFilterIds: List<String>,
    onDismiss: () -> Unit,
    /** The day is null for today. Returns a message when nothing was recorded. */
    onRecord: suspend (filterIds: List<String>, replacedOn: LocalDate?) -> String?,
    onRecorded: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val scope = rememberCoroutineScope()
    var selectedIds by rememberSaveable { mutableStateOf(preselectedFilterIds) }
    var confirming by remember { mutableStateOf<List<FilterSnapshot>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    val selected = filters.filter { it.id in selectedIds }

    PloCareBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, top = 24.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "어떤 필터를 교체했나요?",
                    style = typography.titleLarge,
                    color = colors.TextMain,
                    modifier = Modifier.semantics { heading() },
                )
                Text(text = "교체한 필터를 모두 골라 주세요", style = typography.labelMidMedium, color = colors.GrayChateau)
            }
            Column(
                modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filters.forEach { filter ->
                    ReplacedFilterRow(
                        filter = filter,
                        selected = filter.id in selectedIds,
                        onToggle = {
                            failure = null
                            selectedIds = if (filter.id in selectedIds) selectedIds - filter.id else selectedIds + filter.id
                        },
                    )
                }
            }
            failure?.let {
                Text(
                    text = it,
                    style = typography.labelMidMedium,
                    color = colors.StatusAlert,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PloCareButton(
                    text = "취소",
                    onClick = onDismiss,
                    variant = PloCareButtonVariant.Secondary,
                    modifier = Modifier.weight(1f),
                )
                PloCareButton(
                    text = if (selected.isEmpty()) "교체 기록" else "${selected.size}개 교체 기록",
                    onClick = { confirming = selected },
                    enabled = selected.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }

    confirming?.let { targets ->
        val range = remember(targets) { dateRange(targets.map { it.id }) }
        var replacedOn by remember(targets) { mutableStateOf(range.endInclusive) }
        var pickingDate by remember(targets) { mutableStateOf(false) }
        PloCareConfirmDialog(
            title = "이 필터를 교체했나요?",
            target = replacementTargets(targets),
            message = "교체한 날부터의 사용량을 새 필터로 계산해요.\n24시간 안에 취소할 수 있어요",
            confirmText = "기록하기",
            busy = busy,
            onDismiss = { confirming = null },
            onConfirm = {
                busy = true
                scope.launch {
                    failure = onRecord(targets.map { it.id }, replacedOn.takeIf { it != range.endInclusive })
                    busy = false
                    confirming = null
                    if (failure == null) onRecorded()
                }
            },
        ) {
            // A filter installed today can only have been replaced today.
            if (range.start < range.endInclusive) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ProfileValueRow(
                    value = replacementDayLabel(replacedOn, range.endInclusive),
                    valueColor = colors.TextMain,
                    action = if (pickingDate) "접기" else "날짜 변경",
                    actionColor = colors.Primary,
                    actionStyle = typography.labelMidMedium,
                    onClickLabel = "교체한 날 변경",
                    onClick = { if (!busy) pickingDate = !pickingDate },
                )
                if (pickingDate) {
                    PloCareMonthCalendar(selected = replacedOn, range = range) {
                        replacedOn = it
                        pickingDate = false
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplacedFilterRow(filter: FilterSnapshot, selected: Boolean, onToggle: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.PrimaryContainerLight else colors.Black0Surface)
            .then(if (selected) Modifier.border(1.dp, colors.GradientSecondary, shape) else Modifier)
            .toggleable(value = selected, role = Role.Checkbox, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PloCareCheckMark(checked = selected)
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(colors.filterTypeColor(filter.filterType), RoundedCornerShape(4.dp)),
                )
                Text(
                    text = filterTitle(filter),
                    style = typography.labelLarge,
                    color = colors.TextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(text = filterChoiceUsage(filter), style = typography.labelSmall, color = colors.Black50Muted)
        }
    }
}
