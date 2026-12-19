package com.senplo.plocare.ui.partner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareTextField
import com.senplo.plocare.ui.components.PloCareToastHost
import com.senplo.plocare.ui.components.rememberToastState
import com.senplo.plocare.ui.consumer.mypage.ContactField
import com.senplo.plocare.ui.consumer.mypage.PhoneNumberTransformation
import com.senplo.plocare.ui.consumer.mypage.ProfileValueRow
import com.senplo.plocare.ui.consumer.mypage.formatPhoneNumber
import com.senplo.plocare.ui.consumer.mypage.isValidMobileNumber
import com.senplo.plocare.ui.consumer.mypage.sanitizePhoneDigits
import com.senplo.plocare.ui.consumer.support.SupportHeader
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_chevron_forward

/** Gray page with a back header, scrolling content, and an optional fixed bottom area. */
@Composable
private fun PartnerPage(
    title: String,
    onBack: () -> Unit,
    bottom: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(PloCareColor.Background)
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        SupportHeader(title = title, onBack = onBack)
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content,
        )
        bottom?.invoke()
    }
}

@Composable
private fun PageCard(verticalPadding: Int = 16, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(PloCareColor.White, RoundedCornerShape(12.dp))
            .padding(horizontal = 18.dp, vertical = verticalPadding.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
private fun PageNote(text: String) {
    Text(
        text = text,
        style = PloCareTheme.typography.labelMidMedium,
        color = PloCareColor.Black50Muted,
        modifier = Modifier
            .fillMaxWidth()
            .background(PloCareColor.Black0Surface, RoundedCornerShape(8.dp))
            .padding(12.dp),
    )
}

/** Label on the left, value on the right. */
@Composable
internal fun PartnerKeyValueRow(label: String, value: String, strong: Boolean = false) {
    val typography = PloCareTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = typography.labelMidMedium, color = PloCareColor.Black50Muted)
        Text(text = value, style = if (strong) typography.titleMid else typography.bodyLarge, color = PloCareColor.TextMain)
    }
}

@Composable
private fun CardDivider() = HorizontalDivider(thickness = 1.dp, color = PloCareColor.Black10)

/** 마이페이지 - 프로필 편집 (542:2205). The center sets the center, region, and account. */
@Composable
internal fun PartnerProfileEditScreen(
    profile: PartnerProfile,
    onBack: () -> Unit,
    onSave: (PartnerProfile) -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    var name by rememberSaveable { mutableStateOf(profile.name) }
    var phone by rememberSaveable { mutableStateOf(profile.phoneDigits) }
    var editingPhone by rememberSaveable { mutableStateOf(false) }

    PartnerPage(
        title = "프로필 편집",
        onBack = onBack,
        bottom = {
            PloCareButton(
                text = "저장",
                onClick = { onSave(PartnerProfile(name.trim(), phone)) },
                size = PloCareButtonSize.Large,
                enabled = name.isNotBlank() && isValidMobileNumber(phone),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 24.dp),
            )
        },
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(modifier = Modifier.size(72.dp).background(colors.White, CircleShape), contentAlignment = Alignment.Center) {
                Text(
                    text = profile.initial,
                    style = typography.headSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.Primary,
                )
            }
            Text(text = profile.title, style = typography.titleMid, color = colors.TextMain)
            Text(text = "$PARTNER_SAMPLE_CENTER 소속", style = typography.labelMidMedium, color = colors.Black50Muted)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.White, RoundedCornerShape(12.dp))
                .padding(horizontal = 18.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            ContactField(label = "이름") {
                PloCareTextField(
                    value = name,
                    onValueChange = { name = it.take(PARTNER_NAME_MAX_LENGTH) },
                    placeholder = "이름을 입력해 주세요",
                )
            }
            ContactField(label = "연락처") {
                if (editingPhone) {
                    PloCareTextField(
                        value = phone,
                        onValueChange = { phone = sanitizePhoneDigits(it) },
                        placeholder = "010-0000-0000",
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        visualTransformation = PhoneNumberTransformation,
                    )
                } else {
                    ProfileValueRow(
                        value = formatPhoneNumber(phone),
                        valueColor = colors.TextMain,
                        action = "변경",
                        actionColor = colors.Primary,
                        actionStyle = typography.labelMidMedium.copy(fontWeight = FontWeight.Bold),
                        onClickLabel = "연락처 변경",
                        onClick = { editingPhone = true },
                    )
                }
            }
            FixedField("소속 센터", PARTNER_SAMPLE_CENTER, "변경 불가")
            FixedField("담당 지역", PARTNER_SAMPLE_REGIONS, "센터 지정")
            FixedField("로그인 계정", PARTNER_SAMPLE_ACCOUNT, "변경 불가")
        }
        PageNote("소속 센터와 담당 지역은 센터에서 바꿔요 • 센터 문의 • 공지에서 요청해 주세요")
    }
}

@Composable
private fun FixedField(label: String, value: String, reason: String) {
    ContactField(label = label) {
        ProfileValueRow(
            value = value,
            valueColor = PloCareColor.Black50Muted,
            action = reason,
            actionColor = PloCareColor.Black40Ghost,
            actionStyle = PloCareTheme.typography.labelMidMedium,
        )
    }
}

/** 마이페이지 - 센터 문의 • 공지 (542:2385). Notices and the center phone number are samples without a source yet. */
@Composable
internal fun PartnerCenterScreen(onBack: () -> Unit, onOpenInquiry: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val toast = rememberToastState()
    Box {
        PartnerPage(title = "센터 문의 • 공지", onBack = onBack) {
            PageCard(verticalPadding = 20) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PartnerSectionHeading(PARTNER_SAMPLE_CENTER)
                    PartnerBadge("소속 센터", colors.Primary, colors.PrimaryTint)
                }
                PartnerKeyValueRow("담당 지역", PARTNER_SAMPLE_REGIONS.replace("/", "•"))
                PartnerKeyValueRow("운영 시간", "평일 9:00 – 18:00")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PloCareButton(
                        text = "전화하기",
                        onClick = { toast.show("센터 전화번호가 아직 등록되지 않았어요") },
                        variant = PloCareButtonVariant.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                    PloCareButton(
                        text = "1:1 문의",
                        onClick = onOpenInquiry,
                        variant = PloCareButtonVariant.Secondary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            PartnerSectionHeading("공지", modifier = Modifier.padding(horizontal = 4.dp))
            PageCard {
                sampleCenterNotices.forEachIndexed { index, notice ->
                    if (index > 0) CardDivider()
                    NoticeRow(notice) { toast.show("공지 내용은 준비 중이에요") }
                }
            }
        }
        PloCareToastHost(
            state = toast,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 24.dp),
        )
    }
}

@Composable
private fun NoticeRow(notice: CenterNotice, onClick: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (notice.mustRead) PartnerBadge("필독", colors.StatusAlert, colors.StatusAlert.copy(alpha = 0.15f))
                Text(text = notice.title, style = typography.bodyLarge, color = colors.TextMain)
            }
            Text(text = notice.caption, style = typography.labelMid, color = colors.Black50Muted)
        }
        Icon(
            painter = painterResource(Res.drawable.ic_chevron_forward),
            contentDescription = null,
            tint = colors.Black50Muted,
        )
    }
}

/** 마이페이지 - 작업 • 정산 내역 (542:2299). Every amount is a sample until the settlement rules are decided. */
@Composable
internal fun PartnerSettlementScreen(today: LocalDate, onBack: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val currentMonth = firstOfMonth(today)
    var month by remember { mutableStateOf(currentMonth) }
    val days = remember(today, month) {
        sampleSettlement(today).filter { firstOfMonth(it.date) == month }.groupBy { it.date }
    }
    PartnerPage(title = "작업 • 정산 내역", onBack = onBack) {
        PartnerMonthHeader(
            month = month,
            onPrevious = { month = addMonths(month, -1) },
            onNext = { month = addMonths(month, 1) }.takeIf { month < currentMonth },
        )
        if (month == currentMonth) {
            PageCard(verticalPadding = 20) {
                Row {
                    PartnerMonthMetric("방문 완료", "${samplePartnerMonth.visits}건", Modifier.weight(1f))
                    PartnerMonthMetric("필터 교체", "${samplePartnerMonth.filters}개", Modifier.weight(1f))
                    PartnerMonthMetric("확정 지연", "${samplePartnerMonth.delayed}건", Modifier.weight(1f))
                }
                CardDivider()
                PartnerKeyValueRow("예상 정산액", formatWon(samplePartnerMonth.expectedKrw), strong = true)
                PartnerKeyValueRow("정산 예정일", settlementPayday(month))
            }
        }
        if (days.isEmpty()) {
            PageCard {
                Text(text = "이 달의 작업 내역이 없어요", style = typography.labelMidMedium, color = colors.Black50Muted)
            }
        }
        days.forEach { (date, entries) ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = logDateLabel(date),
                    style = typography.labelMidMedium,
                    color = colors.Black50Muted,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                PageCard {
                    entries.forEachIndexed { index, entry ->
                        if (index > 0) CardDivider()
                        SettlementRow(entry)
                    }
                }
            }
        }
        PageNote("예시 금액 • 정산 기준(건당·필터당 단가, 지급일)이 정해지기 전 샘플이에요")
    }
}

@Composable
private fun SettlementRow(entry: SettlementEntry) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = entry.customer, style = typography.bodyLarge, color = colors.TextMain)
            Text(text = entry.detail, style = typography.labelMidMedium, color = colors.Black50Muted)
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = formatWon(entry.amountKrw),
                style = typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = colors.TextMain,
            )
            Text(
                text = if (entry.excluded) "정산 제외" else "정산 예정",
                style = typography.labelSmall,
                color = if (entry.excluded) colors.Black50Muted else colors.Primary,
            )
        }
    }
}

/** 재고 관리 - 최근 입출고 전체 보기 (523:1933). */
@Composable
internal fun StockLogScreen(today: LocalDate, log: List<StockLogEntry>, onBack: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val shape = RoundedCornerShape(12.dp)
    val days = remember(today, log) { stockLogDays(log, today) }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.Background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        SupportHeader(title = "최근 입출고", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            days.forEach { (date, entries) ->
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PartnerSectionHeading(logDateLabel(date))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.White, shape)
                            .border(1.dp, colors.Black10, shape)
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        entries.forEach { StockLogRow(it, time = stockLogClock(it.at)) }
                    }
                }
            }
            Text(
                text = if (days.isEmpty()) "최근 30일 동안 입출고 기록이 없어요" else "최근 30일 기록이에요",
                style = typography.labelMidMedium,
                color = colors.Black60Body,
            )
        }
    }
}
