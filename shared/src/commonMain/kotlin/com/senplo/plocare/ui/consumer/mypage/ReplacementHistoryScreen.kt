package com.senplo.plocare.ui.consumer.mypage

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.senplo.plocare.domain.filter.FilterReplacementRecord
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.VisitTicket
import com.senplo.plocare.domain.filter.replacedFilters
import com.senplo.plocare.domain.filter.replacementSourceLabel
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareConfirmDialog
import com.senplo.plocare.ui.components.PloCareToastHost
import com.senplo.plocare.ui.components.rememberToastState
import com.senplo.plocare.ui.consumer.RemoteState
import com.senplo.plocare.ui.consumer.filtercare.Visit
import com.senplo.plocare.ui.consumer.filtercare.label
import com.senplo.plocare.ui.consumer.support.SupportHeader
import com.senplo.plocare.ui.consumer.support.SupportSectionTitle
import com.senplo.plocare.ui.consumer.valueOrNull
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlin.time.Clock
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone

/** MyPage `예약 • 교체 이력`: each purifier's visit request and every recorded replacement. No Figma frame. */
@Composable
internal fun ReplacementHistoryScreen(
    devices: List<PurifierDevice>,
    onBack: () -> Unit,
    /** Reads the history again and returns a message when that failed; the last one then stays. */
    onRefresh: suspend () -> String?,
    /** Null on sample data, where a purifier carries its local ticket. */
    visits: RemoteState<List<Visit>>? = null,
    onRetryVisits: () -> Unit = {},
    /** Returns a message when the visit was not cancelled. */
    onCancelVisit: suspend (id: String) -> String? = { null },
    /** Returns a message when the replacement stays recorded. */
    onUndoReplacement: suspend (deviceId: String, replacementId: String) -> String? = { _, _ -> null },
) {
    val colors = PloCareColor
    val toast = rememberToastState()
    val scope = rememberCoroutineScope()
    var cancelling by remember { mutableStateOf<Visit?>(null) }
    var undoing by remember { mutableStateOf<Pair<PurifierDevice, FilterReplacementRecord>?>(null) }
    var busy by remember { mutableStateOf(false) }
    val visitList = visits?.valueOrNull.orEmpty()
    LaunchedEffect(Unit) { onRefresh()?.let(toast::show) }

    Box(modifier = Modifier.fillMaxSize().background(colors.Background).statusBarsPadding()) {
        Column(modifier = Modifier.fillMaxSize()) {
            SupportHeader(title = "예약 • 교체 이력", onBack = onBack)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 12.dp, top = 20.dp, end = 12.dp, bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(32.dp),
            ) {
                if (devices.isEmpty()) {
                    HistoryCard { MutedText("등록된 정수기가 없어요") }
                }
                if (visits is RemoteState.Failed) {
                    HistoryCard {
                        MutedText("방문 예약을 불러오지 못했어요. ${visits.message}")
                        PloCareButton(text = "다시 시도", onClick = onRetryVisits, size = PloCareButtonSize.Small)
                    }
                }
                devices.forEach { device ->
                    DeviceHistory(
                        device = device,
                        visits = visitList.filter { it.purifierId == device.id },
                        onCancelVisit = { cancelling = it },
                        onUndo = { undoing = device to it },
                    )
                }
                // The visits of a deleted purifier stay in the user's records.
                val others = visitList.filter { visit -> devices.none { it.id == visit.purifierId } }
                if (others.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SupportSectionTitle("지운 정수기", modifier = Modifier.padding(horizontal = 4.dp))
                        HistoryCard { VisitRows(others, onCancel = { cancelling = it }) }
                    }
                }
            }
        }
        PloCareToastHost(
            state = toast,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 30.dp),
        )
    }

    cancelling?.let { visit ->
        PloCareConfirmDialog(
            title = "방문 예약을 취소할까요?",
            target = visit.preferences.firstOrNull()?.label(),
            message = "취소한 뒤 다시 요청할 수 있어요",
            dismissText = "닫기",
            confirmText = "예약 취소",
            confirmVariant = PloCareButtonVariant.Danger,
            busy = busy,
            onDismiss = { cancelling = null },
            onConfirm = {
                busy = true
                scope.launch {
                    val failure = onCancelVisit(visit.id)
                    busy = false
                    cancelling = null
                    toast.show(failure ?: "방문 예약을 취소했어요")
                }
            },
        )
    }

    undoing?.let { (device, record) ->
        PloCareConfirmDialog(
            title = "교체 기록을 취소할까요?",
            target = device.replacedFilters(record).joinToString("\n") { "${it.stage}단 ${it.name}" },
            message = "교체하기 전의 사용량과 설치일로 돌아가요",
            dismissText = "닫기",
            confirmText = "기록 취소",
            busy = busy,
            onDismiss = { undoing = null },
            onConfirm = {
                busy = true
                scope.launch {
                    val failure = onUndoReplacement(device.id, record.id.orEmpty())
                    busy = false
                    undoing = null
                    toast.show(failure ?: "교체 기록을 취소했어요")
                }
            },
        )
    }
}

@Composable
private fun VisitRows(visits: List<Visit>, onCancel: (Visit) -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    visits.forEachIndexed { index, visit ->
        if (index > 0) HorizontalDivider(thickness = 1.dp, color = colors.Black10)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HistoryHeading(title = "방문 예약", label = visit.status.label)
            visit.preferences.forEachIndexed { rank, preference ->
                Text(
                    text = "${rank + 1}순위 ${preference.label()}",
                    style = typography.labelMidMedium,
                    color = if (visit.status.isOpen) colors.TextMain else colors.Black50Muted,
                )
            }
            MutedText(visit.filters.joinToString(", ") { "${it.stage}단 ${it.name}" })
            if (visit.status.isOpen) {
                MutedText("담당자가 전화로 방문 시간을 정해요")
                PloCareButton(
                    text = "예약 취소",
                    onClick = { onCancel(visit) },
                    size = PloCareButtonSize.Small,
                    variant = PloCareButtonVariant.Secondary,
                )
            }
        }
    }
}

@Composable
private fun DeviceHistory(
    device: PurifierDevice,
    visits: List<Visit>,
    onCancelVisit: (Visit) -> Unit,
    onUndo: (FilterReplacementRecord) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SupportSectionTitle(device.nickname, modifier = Modifier.padding(horizontal = 4.dp))
        device.visitTicket?.let { VisitCard(it) }
        if (visits.isNotEmpty()) HistoryCard { VisitRows(visits, onCancelVisit) }
        HistoryCard {
            if (device.replacementHistory.isEmpty()) MutedText("아직 교체 기록이 없어요")
            device.replacementHistory.forEachIndexed { index, record ->
                if (index > 0) HorizontalDivider(thickness = 1.dp, color = PloCareColor.Black10)
                ReplacementRow(device, record, onUndo)
            }
        }
    }
}

@Composable
private fun VisitCard(ticket: VisitTicket) {
    HistoryCard {
        HistoryHeading(title = visitTicketLabel(ticket), label = "방문 예약")
    }
}

@Composable
private fun ReplacementRow(device: PurifierDevice, record: FilterReplacementRecord, onUndo: (FilterReplacementRecord) -> Unit) {
    val undoUntil = record.undoUntil?.takeIf { record.canUndo(Clock.System.now()) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ReplacementSummary(device, record)
        if (undoUntil != null) {
            PloCareButton(
                text = "기록 취소",
                onClick = { onUndo(record) },
                size = PloCareButtonSize.Small,
                variant = PloCareButtonVariant.Secondary,
            )
            MutedText(undoDeadlineLabel(undoUntil, TimeZone.currentSystemDefault()))
        }
    }
}

@Composable
private fun ReplacementSummary(device: PurifierDevice, record: FilterReplacementRecord) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        HistoryHeading(title = historyDateLabel(record.replacedOn), label = replacementSourceLabel(record.source))
        device.replacedFilters(record).forEach { filter ->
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
                    text = "${filter.stage}단 ${filter.name}",
                    style = typography.labelMidMedium,
                    color = colors.TextMain,
                )
            }
        }
        historyTotalLabel(record)?.let { MutedText(it) }
    }
}

@Composable
private fun HistoryHeading(title: String, label: String) {
    val typography = PloCareTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, style = typography.bodyLarge, color = PloCareColor.TextMain, modifier = Modifier.weight(1f))
        Text(text = label, style = typography.labelMidMedium, color = PloCareColor.Primary)
    }
}

@Composable
private fun MutedText(text: String) {
    Text(text = text, style = PloCareTheme.typography.labelMidMedium, color = PloCareColor.Black50Muted)
}

@Composable
private fun HistoryCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PloCareColor.White, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}
