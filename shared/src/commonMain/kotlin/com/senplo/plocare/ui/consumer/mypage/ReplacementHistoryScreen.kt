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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.senplo.plocare.domain.filter.FilterReplacementRecord
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.VisitTicket
import com.senplo.plocare.domain.filter.replacedFilters
import com.senplo.plocare.domain.filter.replacementSourceLabel
import com.senplo.plocare.ui.components.PloCareToastHost
import com.senplo.plocare.ui.components.rememberToastState
import com.senplo.plocare.ui.consumer.support.SupportHeader
import com.senplo.plocare.ui.consumer.support.SupportSectionTitle
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme

/** MyPage `예약 • 교체 이력`: each purifier's visit request and every recorded replacement. No Figma frame. */
@Composable
internal fun ReplacementHistoryScreen(
    devices: List<PurifierDevice>,
    onBack: () -> Unit,
    /** Reads the history again and returns a message when that failed; the last one then stays. */
    onRefresh: suspend () -> String?,
) {
    val colors = PloCareColor
    val toast = rememberToastState()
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
                devices.forEach { device -> DeviceHistory(device) }
            }
        }
        PloCareToastHost(
            state = toast,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 30.dp),
        )
    }
}

@Composable
private fun DeviceHistory(device: PurifierDevice) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SupportSectionTitle(device.nickname, modifier = Modifier.padding(horizontal = 4.dp))
        device.visitTicket?.let { VisitCard(it) }
        HistoryCard {
            if (device.replacementHistory.isEmpty()) MutedText("아직 교체 기록이 없어요")
            device.replacementHistory.forEachIndexed { index, record ->
                if (index > 0) HorizontalDivider(thickness = 1.dp, color = PloCareColor.Black10)
                ReplacementRow(device, record)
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
private fun ReplacementRow(device: PurifierDevice, record: FilterReplacementRecord) {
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
        MutedText(historyTotalLabel(record))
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
