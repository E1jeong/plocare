package com.senplo.plocare.ui.consumer.filtercare

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.senplo.plocare.domain.filter.DashboardSnapshot
import com.senplo.plocare.domain.filter.FilterSnapshot
import com.senplo.plocare.domain.filter.PricingPolicy
import com.senplo.plocare.domain.filter.SamplePricingPolicy
import com.senplo.plocare.domain.filter.replacementDateRange
import com.senplo.plocare.network.serverToday
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareToastAction
import com.senplo.plocare.ui.components.PloCareToastHost
import com.senplo.plocare.ui.components.rememberToastState
import com.senplo.plocare.ui.consumer.dashboard.HeaderChip
import com.senplo.plocare.ui.consumer.dashboard.chipTextStyle
import com.senplo.plocare.ui.consumer.dashboard.usagePercentLabel
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.launch
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_chevron_forward
import plocare.shared.generated.resources.ic_tune

// Figma 02 필터 관리 (74:721)
@Composable
fun FilterCareScreen(
    snapshot: DashboardSnapshot,
    preselectedFilterIds: List<String>,
    onBookVisit: (List<String>) -> Unit = {},
    onOpenPurchase: (List<String>) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    /** Records a self-replacement and returns a message when nothing was recorded. */
    onRecordReplacement: suspend (filterIds: List<String>, replacedOn: LocalDate?) -> String? = { _, _ -> null },
    /** Takes the last record back and returns a message when it stays; null when it cannot be undone. */
    undoLastReplacement: () -> (suspend () -> String?)? = { null },
    /** Null with an account: no price is approved and the app sells nothing yet (BP-01). */
    pricingPolicy: PricingPolicy? = SamplePricingPolicy(),
) {
    // A replaced filter has a new ID, so an old target can be gone.
    val targetIds = preselectedFilterIds.filter { id -> snapshot.filters.any { it.id == id } }.ifEmpty {
        snapshot.filters.filter { it.showReplacementRequest }.map { it.id }
    }
    var replacementSheetOpen by rememberSaveable { mutableStateOf(false) }
    val toast = rememberToastState()
    val scope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize()) {
        FilterCareContent(
            snapshot = snapshot,
            pricingPolicy = pricingPolicy,
            onOpenSettings = onOpenSettings,
            onOpenPurchase = { onOpenPurchase(targetIds) },
            onBookVisit = { onBookVisit(targetIds) },
            onRecordReplacement = { replacementSheetOpen = true },
        )
        PloCareToastHost(
            state = toast,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp),
        )
    }

    if (replacementSheetOpen) {
        FilterReplacementSheet(
            filters = snapshot.filters,
            dateRange = { ids -> snapshot.device.replacementDateRange(ids, serverToday()) },
            preselectedFilterIds = targetIds,
            onDismiss = { replacementSheetOpen = false },
            onRecord = onRecordReplacement,
            onRecorded = {
                replacementSheetOpen = false
                toast.show(
                    "필터 교체를 기록했어요",
                    undoLastReplacement()?.let { undo ->
                        PloCareToastAction("취소") {
                            scope.launch { toast.show(undo() ?: "교체 기록을 취소했어요") }
                        }
                    },
                )
            },
        )
    }
}

@Composable
private fun FilterCareContent(
    snapshot: DashboardSnapshot,
    pricingPolicy: PricingPolicy?,
    onOpenSettings: () -> Unit,
    onOpenPurchase: () -> Unit,
    onBookVisit: () -> Unit,
    onRecordReplacement: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography

    Column(modifier = Modifier.fillMaxSize()) {
        // Header (74:851)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "필터 관리",
                style = typography.titleLarge,
                color = colors.TextMain,
                modifier = Modifier.semantics { heading() },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(top = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            DeviceSettingsSection(
                deviceName = snapshot.device.nickname,
                filterCount = snapshot.filters.size,
                onOpenSettings = onOpenSettings,
            )
            // Shown again after the 2026-11-19 hide (user decision 2026-12-04).
            ReplacementMethodSection(
                pricingPolicy = pricingPolicy,
                onOpenPurchase = onOpenPurchase,
                onBookVisit = onBookVisit,
                onRecordReplacement = onRecordReplacement,
            )
            FilterStatusSection(snapshot = snapshot)
        }
    }
}

@Composable
private fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = PloCareTheme.typography.titleMid,
        color = PloCareColor.TextMain,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.semantics { heading() },
    )
}

@Composable
private fun DeviceSettingsSection(
    deviceName: String,
    filterCount: Int,
    onOpenSettings: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val cardShape = RoundedCornerShape(12.dp)

    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle(text = deviceName, modifier = Modifier.weight(1f, fill = false))
            HeaderChip(text = "${filterCount}개 필터", color = colors.Primary)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(colors.White)
                .clickable(role = Role.Button, onClick = onOpenSettings)
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(colors.Black0Surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_tune),
                    contentDescription = null,
                    tint = colors.TextMain,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "정수기 설정 • 1분 보정", style = typography.bodyLarge, color = colors.TextMain)
                Text(text = "모델 • 센서 • 통신 다시 설정", style = typography.labelMidMedium, color = colors.Black50Muted)
            }
            Icon(
                painter = painterResource(Res.drawable.ic_chevron_forward),
                contentDescription = null,
                tint = colors.Black50Muted,
            )
        }
    }
}

@Composable
private fun ReplacementMethodSection(
    pricingPolicy: PricingPolicy?,
    onOpenPurchase: () -> Unit,
    onBookVisit: () -> Unit,
    onRecordReplacement: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val bannerShape = RoundedCornerShape(8.dp)

    Column(
        modifier = Modifier.padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SectionTitle(text = "교체 방법")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReplacementMethodCard(
                title = "직접 교체",
                detail = if (pricingPolicy == null) "정품 필터 구매" else "정품 필터 • 무료 배송",
                price = pricingPolicy?.let { wonFrom(it.defaultFilterUnitPriceKrw) } ?: "판매 준비 중",
                actionLabel = if (pricingPolicy == null) "준비 중" else "구매 • 구독",
                recommended = pricingPolicy != null,
                onAction = onOpenPurchase.takeIf { pricingPolicy != null },
                modifier = Modifier.weight(1f),
            )
            ReplacementMethodCard(
                title = "방문 케어",
                detail = "교체 • 살균 • 점검",
                price = pricingPolicy?.let { wonFrom(it.defaultFilterUnitPriceKrw + it.visitServiceBaseFeeKrw) }
                    ?: "비용은 확인 후 안내",
                actionLabel = "방문예약",
                recommended = false,
                onAction = onBookVisit,
                modifier = Modifier.weight(1f),
            )
        }
        ReplacementRecordCard(onRecordReplacement)
        // Subscription line (77:1571)
        if (pricingPolicy != null) Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.PrimaryContainerLight, bannerShape)
                .border(1.dp, colors.GradientSecondary, bannerShape)
                .padding(12.dp),
        ) {
            Text(
                text = "정기 구독 • 교체 5일 전 자동 배송 • ${pricingPolicy.subscriptionDiscountPercent}% 할인 • 회수 키트 무료",
                style = typography.labelMidMedium,
                color = colors.Primary,
            )
        }
    }
}

/** Entry to [FilterReplacementSheet]; Figma has no frame for recording a replacement the user made. */
@Composable
private fun ReplacementRecordCard(onRecordReplacement: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.White, RoundedCornerShape(12.dp))
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "필터를 직접 바꿨나요?", style = typography.bodyLarge, color = colors.TextMain)
            Text(text = "사용량을 0부터 다시 계산해요", style = typography.labelMidMedium, color = colors.Black50Muted)
        }
        PloCareButton(
            text = "교체했어요",
            onClick = onRecordReplacement,
            size = PloCareButtonSize.Small,
            variant = PloCareButtonVariant.Secondary,
        )
    }
}

@Composable
private fun ReplacementMethodCard(
    title: String,
    detail: String,
    price: String,
    actionLabel: String,
    recommended: Boolean,
    /** Null disables the button. */
    onAction: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(12.dp)

    Column(
        modifier = modifier
            .background(if (recommended) colors.PrimaryContainerLight else colors.White, shape)
            .then(if (recommended) Modifier.border(1.dp, colors.GradientSecondary, shape) else Modifier)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionTitle(text = title, modifier = Modifier.weight(1f))
                if (recommended) {
                    Box(
                        modifier = Modifier
                            .heightIn(min = 22.dp)
                            .background(colors.PrimaryTint, RoundedCornerShape(4.dp))
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(text = "추천", style = chipTextStyle(), color = colors.Primary)
                    }
                }
            }
            Text(text = detail, style = typography.labelSmall, color = colors.Black50Muted)
            Text(text = price, style = typography.labelLarge, color = colors.TextMain)
        }
        PloCareButton(
            text = actionLabel,
            onClick = { onAction?.invoke() },
            enabled = onAction != null,
            size = PloCareButtonSize.Small,
            variant = if (recommended) PloCareButtonVariant.Primary else PloCareButtonVariant.Secondary,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun FilterStatusSection(snapshot: DashboardSnapshot) {
    val colors = PloCareColor

    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle(text = "필터 상태")
            Text(text = "교체가 가까운 순", style = chipTextStyle(), color = colors.Black50Muted)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.White, RoundedCornerShape(12.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            sortedByReplacement(snapshot.filters).forEach { filter ->
                FilterStatusRow(filter = filter, snapshot = snapshot)
            }
        }
    }
}

@Composable
private fun FilterStatusRow(filter: FilterSnapshot, snapshot: DashboardSnapshot) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val filterColor = colors.filterTypeColor(filter.filterType)
    val fraction = usageFraction(filter)
    val trackShape = RoundedCornerShape(100.dp)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${filter.stage}단 ${filter.name}",
                    style = typography.labelLarge,
                    color = colors.TextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Box(
                    modifier = Modifier
                        .heightIn(min = 22.dp)
                        .background(colors.Black0Surface, RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = replacementBadge(filter),
                        style = chipTextStyle(),
                        color = colors.Black60Body,
                    )
                }
            }
            Text(
                text = usagePercentLabel(filter),
                style = typography.labelMidMedium,
                color = colors.TextMain,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .background(filterColor.copy(alpha = 0.2f), trackShape)
                .clearAndSetSemantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) },
        ) {
            if (fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(8.dp)
                        .background(filterColor, trackShape),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = filterStatusDateLabel(filter, snapshot.today),
                style = chipTextStyle(),
                color = colors.Black60Body,
                modifier = Modifier.weight(1f),
            )
            usageOverRatedSpaced(filter)?.let {
                Text(text = it, style = typography.labelMidMedium, color = colors.Black50Muted)
            }
        }
    }
}
