package com.senplo.plocare.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.consumer.support.SupportHeader
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.delay

/**
 * 1-minute flow test (drafts 535:1952, 535:1999, 535:2048; user decision 2026-12-04), opened from the wizard
 * `테스트` pill. It runs a 60-second sample: no sensor stream exists yet (NV-06), so the values are
 * not measured and nothing is saved.
 */
@Composable
internal fun FlowTestScreen(
    deviceTitle: String,
    draft: SettingsDraft?,
    onBack: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    var phase by rememberSaveable { mutableStateOf(FlowTestPhase.READY) }
    var elapsedMillis by rememberSaveable { mutableLongStateOf(0L) }

    LaunchedEffect(phase) {
        if (phase == FlowTestPhase.RUNNING) {
            while (elapsedMillis < FLOW_TEST_MILLIS) {
                delay(TICK_MILLIS)
                elapsedMillis = (elapsedMillis + TICK_MILLIS).coerceAtMost(FLOW_TEST_MILLIS)
            }
            phase = FlowTestPhase.DONE
        }
    }

    val liters = sampleFlowTestLiters(elapsedMillis)
    val progress = elapsedMillis.toFloat() / FLOW_TEST_MILLIS

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.Background)
            .statusBarsPadding(),
    ) {
        SupportHeader(title = "1분 유량 테스트", onBack = onBack)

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
                    text = draft?.model?.let { "${it.makerName} • ${it.modelName} • 필터 ${it.filters.size}개" }
                        ?: UNKNOWN_VALUE,
                    style = typography.labelMidMedium,
                    color = colors.Black50Muted,
                )
            }

            TestCard(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = when (phase) {
                        FlowTestPhase.READY -> "정수기 물을 틀고 시작을 눌러 주세요"
                        FlowTestPhase.RUNNING -> "1분 동안 물을 계속 틀어 두세요"
                        FlowTestPhase.DONE -> "테스트를 마쳤어요 • 물을 잠가 주세요"
                    },
                    style = typography.bodyLarge,
                    color = colors.TextMain,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
                Text(
                    text = "${flowTestSecondsLeft(elapsedMillis)}초",
                    style = typography.headLarge,
                    color = colors.Primary,
                )
                ProgressBar(progress = progress)
                Row(modifier = Modifier.fillMaxWidth()) {
                    Stat(label = "흐른 양", value = "${formatOneDecimal(liters)} L", modifier = Modifier.weight(1f))
                    Stat(
                        label = "평균 유량",
                        value = if (phase == FlowTestPhase.DONE) "${formatOneDecimal(SAMPLE_FLOW_L_PER_MIN)} L/분" else "-",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.PrimaryContainerLight, RoundedCornerShape(8.dp))
                    .padding(12.dp),
            ) {
                Text(
                    text = "샘플 화면이에요 • 센서 연결 전이라 실제 측정값이 아니며 저장되지 않아요",
                    style = typography.labelMidMedium,
                    color = colors.Primary,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (phase) {
                FlowTestPhase.READY -> PloCareButton(
                    text = "테스트 시작",
                    onClick = { phase = FlowTestPhase.RUNNING },
                    size = PloCareButtonSize.Large,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowTestPhase.RUNNING -> PloCareButton(
                    text = "중지",
                    onClick = {
                        phase = FlowTestPhase.READY
                        elapsedMillis = 0L
                    },
                    size = PloCareButtonSize.Large,
                    variant = PloCareButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowTestPhase.DONE -> {
                    PloCareButton(
                        text = "다시 테스트",
                        onClick = {
                            elapsedMillis = 0L
                            phase = FlowTestPhase.RUNNING
                        },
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
            }
        }
    }
}

private const val TICK_MILLIS = 100L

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
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text = label, style = PloCareTheme.typography.labelMidMedium, color = PloCareColor.Black50Muted)
        Text(text = value, style = PloCareTheme.typography.titleMid, color = PloCareColor.TextMain)
    }
}
