package com.senplo.plocare.ui.partner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.senplo.plocare.domain.filter.DashboardSnapshot
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareCheckMark
import com.senplo.plocare.ui.components.PloCareCheckboxStyle
import com.senplo.plocare.ui.consumer.support.SupportHeader
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlin.time.Instant

/** 고객 현장 - 센서 • 하드웨어 점검 (550:2568). Shows the last received record only; nothing is measured live. */
@Composable
internal fun SensorDiagnosticsScreen(
    visit: PartnerVisitFixture?,
    snapshot: DashboardSnapshot?,
    now: Instant,
    onBack: () -> Unit,
    onConfirmed: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val view = remember(snapshot, now) { snapshot?.let { sensorDiagnosticsView(it, now) } }
    var clampSeated by rememberSaveable { mutableStateOf(false) }
    var noLeak by rememberSaveable { mutableStateOf(false) }
    var commsObserved by rememberSaveable { mutableStateOf(false) }
    var formError by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmed by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        SupportHeader(title = "센서 • 하드웨어 점검", onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            if (visit == null || view == null) {
                Text(
                    text = if (visit == null) "고객을 찾을 수 없어요" else "방문과 연결된 정수기를 찾을 수 없어요",
                    style = typography.labelMidMedium,
                    color = colors.Black50Muted,
                )
                return@Column
            }
            Text(
                text = "${visit.maskedName} • ${view.deviceNickname}",
                style = typography.labelMidMedium,
                color = colors.Black50Muted,
            )
            if (confirmed) {
                DiagnosticsCard {
                    PartnerSectionHeading(diagnosticsConfirmationTitle())
                    Text(text = diagnosticsConfirmationDetail(), style = typography.labelMidMedium, color = colors.Black50Muted)
                }
                return@Column
            }
            DiagnosticsSection("기기") {
                DiagnosticsCard {
                    PartnerKeyValueRow("센서", view.deviceId)
                    PartnerKeyValueRow("센서 설치일", view.installedOn)
                    PartnerKeyValueRow("마지막 수신", view.telemetryLabel)
                }
            }
            DiagnosticsSection("통신") {
                DiagnosticsCard {
                    ConnectionRow("Wi-Fi / BLE", view.wifiLabel, received = view.telemetryFresh)
                    ConnectionRow("NB-IoT", view.nbiotLabel, received = false)
                }
            }
            DiagnosticsSection("정전용량 센서") {
                DiagnosticsCard {
                    Text(text = view.signalLabel, style = typography.bodyLarge, color = colors.TextMain)
                    Text(
                        text = "표시 값은 기기의 마지막 수신 기록이에요",
                        style = typography.labelMidMedium,
                        color = colors.Black50Muted,
                    )
                }
            }
            DiagnosticsSection("현장 육안 확인") {
                Text(text = "실시간 측정이 아니에요", style = typography.labelMidMedium, color = colors.Black50Muted)
                VisualCheckRow("클램프가 파이프에 고정됨", clampSeated) { clampSeated = it }
                VisualCheckRow("배관 누수 없음", noLeak) { noLeak = it }
                VisualCheckRow("통신 상태를 현장에서 확인함", commsObserved) { commsObserved = it }
            }
        }
        if (visit != null && view != null) {
            // Beside the button, so it is visible wherever the page is scrolled.
            formError?.let {
                Text(
                    text = it,
                    style = typography.labelMidMedium,
                    color = colors.StatusAlert,
                    modifier = Modifier.padding(start = 12.dp, top = 12.dp, end = 12.dp),
                )
            }
            PloCareButton(
                text = if (confirmed) "고객 정보로 돌아가기" else "점검 내용 확인",
                onClick = {
                    if (confirmed) {
                        onConfirmed()
                    } else {
                        formError = validateSensorDiagnostics(SensorDiagnosticsDraft(clampSeated, noLeak, commsObserved))
                        confirmed = formError == null
                    }
                },
                size = PloCareButtonSize.Large,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
            )
        }
    }
}

@Composable
private fun DiagnosticsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PartnerSectionHeading(title)
        content()
    }
}

@Composable
private fun DiagnosticsCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PloCareColor.White, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun ConnectionRow(label: String, value: String, received: Boolean) {
    val colors = PloCareColor
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(if (received) colors.StatusDone else colors.Black40Ghost, CircleShape))
        Box(Modifier.weight(1f)) { PartnerKeyValueRow(label, value) }
    }
}

@Composable
private fun VisualCheckRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val colors = PloCareColor
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (checked) colors.PrimaryContainerLight else colors.White)
            .border(1.dp, if (checked) colors.GradientSecondary else colors.Black10, shape)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PloCareCheckMark(checked = checked, uncheckedStyle = PloCareCheckboxStyle.OutlineEmpty)
        Text(text = label, style = PloCareTheme.typography.labelLarge, color = colors.TextMain)
    }
}
