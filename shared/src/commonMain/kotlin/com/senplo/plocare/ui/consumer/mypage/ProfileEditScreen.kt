package com.senplo.plocare.ui.consumer.mypage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareConfirmDialog
import com.senplo.plocare.ui.components.PloCareTextField
import com.senplo.plocare.ui.components.PloCareToastHost
import com.senplo.plocare.ui.components.rememberToastState
import com.senplo.plocare.ui.consumer.support.SupportHeader
import com.senplo.plocare.ui.consumer.support.SupportSectionTitle
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_chevron_forward

private enum class AccountDialog { LOGOUT, DELETE }

/**
 * Profile edit (draft 536:2157) with its modals: logout (558:2575), account deletion (558:2584), and deletion
 * with a running subscription (558:2593). A null [account] shows the Figma sample profile.
 */
@Composable
internal fun ProfileEditScreen(
    account: AppSession?,
    /** Null until the user registers it. */
    contact: ContactAddressDraft?,
    onBack: () -> Unit,
    onSave: (name: String) -> Unit,
    onChangeContact: () -> Unit,
    onLogout: suspend () -> Unit,
    /** Deletes the account and returns a message when that failed. */
    onDeleteAccount: suspend () -> String?,
    hasSubscription: Boolean,
    onOpenSubscription: () -> Unit,
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val scope = rememberCoroutineScope()
    val toast = rememberToastState()
    var name by rememberSaveable { mutableStateOf(editableProfileName(account)) }
    var dialog by remember { mutableStateOf<AccountDialog?>(null) }
    var busy by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize().background(colors.Background).statusBarsPadding()) {
        Column(modifier = Modifier.fillMaxSize().imePadding()) {
            SupportHeader(title = "프로필 편집", onBack = onBack)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ProfileAvatar(account)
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
                            onValueChange = { name = it.take(PROFILE_NAME_MAX_LENGTH) },
                            placeholder = "이름을 입력해 주세요",
                        )
                    }
                    ContactField(label = "로그인 계정") {
                        ProfileValueRow(
                            value = profileAccountLine(account),
                            valueColor = colors.Black50Muted,
                            action = "변경 불가",
                            actionColor = colors.Black40Ghost,
                            actionStyle = typography.labelMidMedium,
                        )
                    }
                    ContactField(label = "연락처") {
                        ContactValueRow(
                            value = profilePhone(account, contact),
                            description = "연락처",
                            onClick = onChangeContact,
                        )
                    }
                    ContactField(label = "주소") {
                        ContactValueRow(
                            value = profileAddress(account, contact),
                            description = "주소",
                            onClick = onChangeContact,
                        )
                    }
                }
                SupportSectionTitle("계정", modifier = Modifier.padding(horizontal = 4.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.White, RoundedCornerShape(12.dp))
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    AccountRow(title = "로그아웃", titleColor = colors.TextMain) { dialog = AccountDialog.LOGOUT }
                    HorizontalDivider(thickness = 1.dp, color = colors.Black10)
                    AccountRow(
                        title = "회원 탈퇴",
                        titleColor = colors.Black50Muted,
                        subtitle = if (hasSubscription) "구독 중이면 해지 후 탈퇴할 수 있어요" else "모든 기록이 지워져요",
                    ) { dialog = AccountDialog.DELETE }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 24.dp),
            ) {
                PloCareButton(
                    text = "저장",
                    onClick = { onSave(name.trim()) },
                    size = PloCareButtonSize.Large,
                    enabled = name.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        PloCareToastHost(
            state = toast,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 110.dp),
        )
    }

    when (dialog) {
        AccountDialog.LOGOUT -> PloCareConfirmDialog(
            title = "로그아웃할까요?",
            message = "다시 로그인하면 등록한 정수기와\n필터 정보를 그대로 볼 수 있어요",
            confirmText = "로그아웃",
            busy = busy,
            onDismiss = { dialog = null },
            onConfirm = {
                busy = true
                scope.launch {
                    onLogout()
                    busy = false
                    dialog = null
                }
            },
        )
        AccountDialog.DELETE -> if (hasSubscription) {
            PloCareConfirmDialog(
                title = "구독을 먼저 해지해 주세요",
                message = "정기 구독이 남아 있으면 탈퇴할 수 없어요.\n해지한 뒤 다시 시도해 주세요",
                dismissText = "닫기",
                confirmText = "마이페이지로",
                onDismiss = { dialog = null },
                onConfirm = {
                    dialog = null
                    onOpenSubscription()
                },
            )
        } else {
            PloCareConfirmDialog(
                title = "정말 탈퇴할까요?",
                message = "탈퇴하면 정수기 • 필터 • 리포트 기록이\n모두 지워지고 되돌릴 수 없어요",
                confirmText = "탈퇴",
                confirmVariant = PloCareButtonVariant.Danger,
                busy = busy,
                onDismiss = { dialog = null },
                onConfirm = {
                    busy = true
                    scope.launch {
                        val failure = onDeleteAccount()
                        busy = false
                        dialog = null
                        if (failure != null) toast.show(failure)
                    }
                },
            )
        }
        null -> Unit
    }
}

@Composable
private fun ProfileAvatar(account: AppSession?) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier.size(72.dp).background(colors.White, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = profileInitial(account),
                style = typography.headSmall.copy(fontWeight = FontWeight.Bold),
                color = colors.Primary,
            )
        }
        Text(text = profileName(account), style = typography.titleMid, color = colors.TextMain)
    }
}

@Composable
private fun ContactValueRow(value: String?, description: String, onClick: () -> Unit) {
    val colors = PloCareColor
    ProfileValueRow(
        value = value ?: "미등록",
        valueColor = if (value == null) colors.Black40Ghost else colors.TextMain,
        action = if (value == null) "등록" else "변경",
        actionColor = colors.Primary,
        actionStyle = PloCareTheme.typography.labelMidMedium.copy(fontWeight = FontWeight.Bold),
        onClickLabel = "$description ${if (value == null) "등록" else "변경"}",
        onClick = onClick,
    )
}

/** Figma `input`: a value with a trailing text action. */
@Composable
internal fun ProfileValueRow(
    value: String,
    valueColor: Color,
    action: String,
    actionColor: Color,
    actionStyle: TextStyle,
    onClickLabel: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(PloCareColor.Black0Surface)
            .then(
                if (onClick == null) {
                    Modifier
                } else {
                    Modifier.clickable(role = Role.Button, onClickLabel = onClickLabel, onClick = onClick)
                },
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = value,
            style = PloCareTheme.typography.labelLarge,
            color = valueColor,
            modifier = Modifier.weight(1f),
        )
        Text(text = action, style = actionStyle, color = actionColor)
    }
}

@Composable
private fun AccountRow(title: String, titleColor: Color, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = PloCareTheme.typography.bodyLarge, color = titleColor)
            if (subtitle != null) {
                Text(text = subtitle, style = PloCareTheme.typography.labelMidMedium, color = PloCareColor.Black50Muted)
            }
        }
        Icon(
            painter = painterResource(Res.drawable.ic_chevron_forward),
            contentDescription = null,
            tint = PloCareColor.Black50Muted,
        )
    }
}
