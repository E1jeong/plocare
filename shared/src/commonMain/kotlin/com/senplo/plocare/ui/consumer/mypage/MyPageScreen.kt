package com.senplo.plocare.ui.consumer.mypage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.notification.ReplacementReminders
import com.senplo.plocare.notification.rememberNotificationPermission
import com.senplo.plocare.ui.components.PloCareConfirmDialog
import com.senplo.plocare.ui.components.PloCareToggle
import com.senplo.plocare.ui.consumer.dashboard.AddPurifierSheet
import com.senplo.plocare.ui.consumer.dashboard.chipTextStyle
import com.senplo.plocare.ui.settings.PurifierAdder
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_add
import plocare.shared.generated.resources.ic_chevron_forward
import plocare.shared.generated.resources.ic_person_edit

// Figma 04 마이페이지 (79:3393)
@Composable
fun MyPageScreen(
    devices: List<PurifierDevice>,
    onOpenDeviceSettings: (deviceId: String) -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenContactAddress: () -> Unit = {},
    onBookVisit: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenFaq: () -> Unit = {},
    onOpenInquiry: () -> Unit = {},
    onAddPurifier: PurifierAdder? = null,
    /** The signed-in user; null shows the Figma sample profile. */
    account: AppSession? = null,
    contactStatus: ContactStatus = ContactStatus.MISSING,
    visitSummary: VisitSummary = VisitSummary.None,
    /** Null when the platform shows no notifications. */
    reminders: ReplacementReminders? = null,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    var addSheetOpen by rememberSaveable { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        // Header (79:3396)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "마이페이지",
                style = typography.titleLarge,
                color = colors.TextMain,
                modifier = Modifier.semantics { heading() },
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(top = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(32.dp),
        ) {
            // 79:3403
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SectionTitle(if (account == null) "내 정보 • 구독 • 예약을 한곳에서" else "내 정보 • 예약을 한곳에서")
                ProfileCard(
                    account = account,
                    contactStatus = contactStatus,
                    onOpenProfile = onOpenProfile,
                    onOpenContactAddress = onOpenContactAddress,
                )
                Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SubscriptionCard(isSample = account == null, modifier = Modifier.weight(1f).fillMaxHeight())
                    VisitCard(
                        summary = visitSummary,
                        // A visit needs a purifier, so without one the button starts with adding it.
                        onBookVisit = { if (devices.isEmpty()) addSheetOpen = true else onBookVisit() },
                        onOpenHistory = onOpenHistory,
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    )
                }
            }

            // 79:3421
            Column(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionTitle("내 정수기")
                    AddPurifierButton(onClick = { addSheetOpen = true })
                }
                if (devices.isNotEmpty()) {
                    ListCard {
                        devices.forEachIndexed { index, device ->
                            if (index > 0) ListDivider()
                            NavigationRow(
                                title = device.nickname,
                                subtitle = purifierSummary(device),
                                onClick = { onOpenDeviceSettings(device.id) },
                            )
                        }
                    }
                }
            }

            // 79:3656
            Column(
                modifier = Modifier.padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SectionTitle("이용 • 설정")
                SettingsCard(onOpenHistory = onOpenHistory, onOpenFaq = onOpenFaq, onOpenInquiry = onOpenInquiry) {
                    if (account == null) SampleAlertRow() else ReplacementAlertRow(reminders, devices)
                }
            }
        }
    }

    if (addSheetOpen) {
        AddPurifierSheet(onDismiss = { addSheetOpen = false }, adder = onAddPurifier)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = PloCareTheme.typography.titleMid,
        color = PloCareColor.TextMain,
        modifier = Modifier.semantics { heading() },
    )
}

@Composable
private fun WhiteCard(
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .background(PloCareColor.White, RoundedCornerShape(12.dp))
            .padding(16.dp),
        verticalArrangement = verticalArrangement,
        content = content,
    )
}

// Profile card (79:3408)
@Composable
private fun ProfileCard(
    account: AppSession?,
    contactStatus: ContactStatus,
    onOpenProfile: () -> Unit,
    onOpenContactAddress: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    WhiteCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(colors.Black0Surface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = profileInitial(account),
                    style = typography.titleMid.copy(fontWeight = FontWeight.Bold),
                    color = colors.Primary,
                    textAlign = TextAlign.Center,
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profileName(account),
                    style = typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                    color = colors.TextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = profileAccountLine(account),
                    style = typography.labelMidMedium,
                    color = colors.Black50Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // person_edit (79:3568)
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onOpenProfile),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(Res.drawable.ic_person_edit),
                    contentDescription = "내 정보 수정",
                    tint = colors.GradientMain,
                )
            }
        }
        // 79:3569
        ActionBar(
            label = contactStatus.label,
            action = contactStatus.action,
            onClick = onOpenContactAddress,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Figma 79:3569 / 79:3621: `#F6F8FD` bar with a bold link and an 18dp chevron. */
@Composable
private fun ActionBar(
    action: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String? = null,
) {
    val colors = PloCareColor
    val style = chipTextStyle()
    Row(
        modifier = modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(colors.Black0Surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (label != null) {
            Text(text = label, style = style, color = colors.Primary, modifier = Modifier.weight(1f, fill = false))
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = action, style = style.copy(fontWeight = FontWeight.Bold), color = colors.Primary)
            Icon(
                painter = painterResource(Res.drawable.ic_chevron_forward),
                contentDescription = null,
                tint = colors.Primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

// Subscription card (79:3590): the Figma sample only without an account; no subscription backend exists (NV-07, BP-01).
@Composable
private fun SubscriptionCard(isSample: Boolean, modifier: Modifier = Modifier) {
    WhiteCard(modifier = modifier, verticalArrangement = Arrangement.SpaceBetween) {
        CardHeading(label = "정기 구독", value = if (isSample) "이용 중" else "준비 중")
        // 79:3629: 38dp row; Figma's 8px line height is its typography anomaly, so the chip style is used.
        Box(modifier = Modifier.height(38.dp), contentAlignment = Alignment.CenterStart) {
            Text(text = if (isSample) "다음 배송 11월 5일" else "아직 신청할 수 없어요", style = chipTextStyle(), color = PloCareColor.Primary)
        }
    }
}

// Visit card (79:3610): Figma has only the empty state; an open visit shows its status and first preference.
@Composable
private fun VisitCard(
    summary: VisitSummary,
    onBookVisit: () -> Unit,
    onOpenHistory: () -> Unit,
    modifier: Modifier = Modifier,
) {
    WhiteCard(modifier = modifier, verticalArrangement = Arrangement.SpaceBetween) {
        Column(modifier = Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CardHeading(label = "방문 예약", value = summary.title)
            summary.detail?.let {
                Text(text = it, style = PloCareTheme.typography.labelMidMedium, color = PloCareColor.Black50Muted)
            }
        }
        if (summary == VisitSummary.None) {
            ActionBar(action = "방문 예약하기", onClick = onBookVisit, modifier = Modifier.fillMaxWidth())
        } else {
            ActionBar(action = "예약 보기", onClick = onOpenHistory, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun CardHeading(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, style = PloCareTheme.typography.labelMidMedium, color = PloCareColor.TextMain)
        Text(text = value, style = PloCareTheme.typography.titleMid, color = PloCareColor.TextMain)
    }
}

// 79:3630: borderless text button with an 18dp add glyph.
@Composable
private fun AddPurifierButton(onClick: () -> Unit) {
    val colors = PloCareColor
    Row(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // ic_add draws the 13dp glyph centered in 24dp; Figma add_2 centers it in 18dp.
        Box(modifier = Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(Res.drawable.ic_add),
                contentDescription = null,
                tint = colors.Primary,
                modifier = Modifier.requiredSize(24.dp),
            )
        }
        Text(text = "정수기 추가", style = chipTextStyle().copy(fontWeight = FontWeight.Bold), color = colors.Primary)
    }
}

/** Figma "Background+Border" list card (79:3642, 79:3664). */
@Composable
private fun ListCard(content: @Composable ColumnScope.() -> Unit) {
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
private fun ListDivider() {
    HorizontalDivider(thickness = 1.dp, color = PloCareColor.Black10)
}

@Composable
private fun RowTexts(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = title,
            style = PloCareTheme.typography.bodyLarge,
            color = PloCareColor.TextMain,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(text = subtitle, style = PloCareTheme.typography.labelMidMedium, color = PloCareColor.Black50Muted)
    }
}

/** List row (283:6603): title, subtitle, and a trailing 24dp chevron. */
@Composable
private fun NavigationRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowTexts(title = title, subtitle = subtitle, modifier = Modifier.weight(1f))
        Icon(
            painter = painterResource(Res.drawable.ic_chevron_forward),
            contentDescription = null,
            tint = PloCareColor.Black50Muted,
        )
    }
}

// Settings list (79:3664) without its subscription row, because no subscription exists yet. The draft's history subtitle also names purchases, which the app does not have.
@Composable
private fun SettingsCard(
    onOpenHistory: () -> Unit,
    onOpenFaq: () -> Unit,
    onOpenInquiry: () -> Unit,
    alertRow: @Composable () -> Unit,
) {
    ListCard {
        NavigationRow(title = "예약 • 교체 이력", subtitle = "방문 예약 • 필터 교체 기록", onClick = onOpenHistory)
        ListDivider()
        alertRow()
        ListDivider()
        NavigationRow(title = "자주 묻는 질문", subtitle = "종류별 Q&A • 먼저 찾아보기", onClick = onOpenFaq)
        ListDivider()
        NavigationRow(
            title = "1:1 문의 • 약관",
            subtitle = "전화 대신 문의 → 답변 또는 담당자 전화(안심번호)",
            onClick = onOpenInquiry,
        )
    }
}

@Composable
private fun AlertRow(subtitle: String, checked: Boolean?, onCheckedChange: (Boolean) -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowTexts(title = "교체 알림", subtitle = subtitle, modifier = Modifier.weight(1f))
        if (checked != null) {
            PloCareToggle(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.semantics { contentDescription = "교체 알림" },
            )
        }
    }
}

@Composable
private fun SampleAlertRow() {
    var checked by rememberSaveable { mutableStateOf(false) }
    AlertRow(subtitle = "교체가 가까울 때 알림 받기", checked = checked) { checked = it }
}

/** The toggle is on only while the phone really shows the notifications. */
@Composable
private fun ReplacementAlertRow(reminders: ReplacementReminders?, devices: List<PurifierDevice>) {
    val permission = rememberNotificationPermission()
    if (reminders == null || permission == null) {
        AlertRow(subtitle = "이 기기에서는 아직 알림을 보낼 수 없어요", checked = null)
        return
    }
    val enabled by reminders.enabled.collectAsState()
    var granted by remember { mutableStateOf(permission.granted) }
    var settingsDialogOpen by rememberSaveable { mutableStateOf(false) }
    // The user can change the permission in the system settings.
    LifecycleResumeEffect(permission) {
        granted = permission.granted
        onPauseOrDispose { }
    }
    AlertRow(
        subtitle = if (enabled && !granted) "휴대폰 설정에서 알림이 꺼져 있어요" else "교체 일주일 전과 당일에 알려 드려요",
        checked = enabled && granted,
    ) { checked ->
        if (!checked) {
            reminders.setEnabled(false, devices)
        } else {
            permission.request { allowed ->
                granted = allowed
                // Kept on, so that allowing it in the system settings is enough.
                reminders.setEnabled(true, devices)
                if (!allowed) settingsDialogOpen = true
            }
        }
    }
    if (settingsDialogOpen) {
        PloCareConfirmDialog(
            title = "알림이 꺼져 있어요",
            message = "휴대폰 설정에서 플로케어 알림을 허용하면\n교체할 때를 알려 드릴게요",
            dismissText = "나중에",
            confirmText = "설정 열기",
            onDismiss = { settingsDialogOpen = false },
            onConfirm = {
                settingsDialogOpen = false
                permission.openSettings()
            },
        )
    }
}
