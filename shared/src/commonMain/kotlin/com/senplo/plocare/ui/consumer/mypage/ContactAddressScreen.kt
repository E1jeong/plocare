package com.senplo.plocare.ui.consumer.mypage

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.senplo.plocare.ui.components.PloCareBottomSheet
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareButtonSize
import com.senplo.plocare.ui.components.PloCareButtonVariant
import com.senplo.plocare.ui.components.PloCareConfirmDialog
import com.senplo.plocare.ui.components.PloCareTextField
import com.senplo.plocare.ui.components.PloCareToastHost
import com.senplo.plocare.ui.components.rememberToastState
import com.senplo.plocare.ui.consumer.ContactSaveResult
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.ic_back

/**
 * Figma 11 연락처·주소 등록 (114:1721). A saved contact with both consents opens without the consent part, unless
 * the server asks for it. The signature stays on the phone; the server gets the document versions.
 */
@Composable
internal fun ContactAddressScreen(
    onBack: () -> Unit,
    onSave: suspend (draft: ContactAddressDraft, withConsent: Boolean) -> ContactSaveResult,
    /** Called after a save or a deletion. */
    onFinished: () -> Unit,
    /** The saved contact; null when there is none. */
    saved: ContactAddressDraft? = null,
    /** Shown in the name field of a new contact. */
    defaultName: String = "",
    /** Returns a message when the deletion failed. */
    onDelete: suspend () -> String? = { null },
    onOpenTerms: (ContactConsent) -> Unit = {},
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    // Saved, so opening a terms document does not lose the input.
    var draft by rememberSaveable(stateSaver = ContactAddressDraftSaver) { mutableStateOf(saved ?: ContactAddressDraft(name = defaultName)) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val signature = remember { SignatureState() }
    var consentNeeded by rememberSaveable { mutableStateOf(saved?.hasConsents != true) }
    var busy by remember { mutableStateOf(false) }
    var deleteOpen by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val toast = rememberToastState()
    val canSave = !busy && draft.hasContactBasics(requireName = false) &&
        (!consentNeeded || draft.hasRequiredAgreement(signature.isSigned))

    fun save() {
        busy = true
        scope.launch {
            when (val result = onSave(draft, consentNeeded)) {
                ContactSaveResult.Saved -> onFinished()
                ContactSaveResult.ConsentRequired -> {
                    consentNeeded = true
                    draft = draft.copy(privacyConsent = false, partnerConsent = false)
                    toast.show("저장하려면 아래 항목에 동의해 주세요.")
                }
                is ContactSaveResult.Failed -> toast.show(result.message)
            }
            busy = false
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.White).statusBarsPadding()) {
        Column(modifier = Modifier.fillMaxSize().imePadding()) {
            // Header (114:1724)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(role = Role.Button, onClick = onBack)
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(painter = painterResource(Res.drawable.ic_back), contentDescription = "뒤로", tint = colors.TextMain)
                    Text(
                        text = "연락처 • 주소 등록",
                        style = typography.titleLarge,
                        color = colors.TextMain,
                        modifier = Modifier.semantics { heading() },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 8.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // Not in the frame: the visiting partner needs a name to ask for.
                    ContactField(label = "성함", optional = true) {
                        PloCareTextField(
                            value = draft.name,
                            onValueChange = { draft = draft.copy(name = it.take(CONTACT_NAME_MAX_LENGTH)) },
                            placeholder = "예) 홍길동",
                        )
                    }
                    ContactPhoneField(
                        digits = draft.phoneDigits,
                        onDigitsChange = { draft = draft.copy(phoneDigits = it) },
                        safeNumberBadge = false,
                    )
                    ContactAddressFields(
                        address = draft.address,
                        onAddressChange = { draft = draft.withTypedAddress(it) },
                        addressDetail = draft.addressDetail,
                        onAddressDetailChange = {
                            draft = draft.copy(addressDetail = it.take(CONTACT_ADDRESS_DETAIL_MAX_LENGTH))
                        },
                        onSearchAddress = { searchOpen = true },
                    )
                    ContactNoteField(
                        label = "요청사항",
                        note = draft.note,
                        onNoteChange = { draft = draft.copy(note = it) },
                        showCounter = true,
                    )
                    if (consentNeeded) {
                        ContactConsentRows(
                            draft = draft,
                            onConsentChange = { consent, agreed -> draft = draft.withConsent(consent, agreed) },
                            onOpenTerms = onOpenTerms,
                        )
                        ContactSignatureField(state = signature, padHeight = 100.dp)
                    }
                    if (saved != null) {
                        Text(
                            text = "연락처 • 주소 삭제",
                            style = typography.labelMidMedium,
                            color = colors.Black50Muted,
                            textDecoration = TextDecoration.Underline,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable(role = Role.Button, enabled = !busy) { deleteOpen = true }
                                .padding(vertical = 12.dp),
                        )
                    }
                }
                // 114:1884
                Text(
                    text = "필터 관리에서 구매• 예약을 처음 누를 때도 같은 내용을 받아요. 등록한 정보는 이 화면에서 언제든 바꿀 수 있어요",
                    style = typography.labelMidMedium,
                    color = colors.Black50Muted,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            // Bottom action (114:1793)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 16.dp),
            ) {
                PloCareButton(
                    text = if (consentNeeded) "동의하고 저장" else "저장",
                    onClick = { save() },
                    size = PloCareButtonSize.Large,
                    enabled = canSave,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        PloCareToastHost(
            state = toast,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 110.dp),
        )
    }

    if (deleteOpen) {
        PloCareConfirmDialog(
            title = "연락처와 주소를 지울까요?",
            message = "동의 기록도 함께 지워져요.\n진행 중인 방문 예약에는 그대로 남아 있어요",
            confirmText = "삭제",
            confirmVariant = PloCareButtonVariant.Danger,
            busy = busy,
            onDismiss = { deleteOpen = false },
            onConfirm = {
                busy = true
                scope.launch {
                    val failure = onDelete()
                    busy = false
                    deleteOpen = false
                    if (failure == null) onFinished() else toast.show(failure)
                }
            },
        )
    }

    if (searchOpen) {
        AddressSearchDialog(
            onSelected = { address, postcode ->
                draft = draft.copy(address = address.take(CONTACT_ADDRESS_MAX_LENGTH), postcode = postcode)
                searchOpen = false
            },
            onDismiss = { searchOpen = false },
        )
    }
}

private enum class ContactSheetStep { CONTACT, AGREEMENT }

/** First purchase/visit entry: contact sheet (79:1713), then the agreement sheet (180:1079). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ContactOnboardingSheet(
    onDismiss: () -> Unit,
    onSave: (ContactAddressDraft) -> Unit,
    initial: ContactAddressDraft = ContactAddressDraft(),
    onSearchAddress: () -> Unit = {},
    onOpenTerms: (ContactConsent) -> Unit = {},
) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    var step by remember { mutableStateOf(ContactSheetStep.CONTACT) }
    var draft by remember { mutableStateOf(initial) }
    val signature = remember { SignatureState() }

    PloCareBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, top = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            val (title, subtitle) = when (step) {
                ContactSheetStep.CONTACT -> "주문•방문에 필요한 정보예요" to "처음 한 번만 받고 마이페이지에 저장돼요"
                ContactSheetStep.AGREEMENT -> "서비스 이용을 위해 동의해주세요" to "원활한 서비스 이용을 위해 꼭 필요한 항목만 받아요"
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = title,
                    style = typography.titleLarge,
                    color = colors.TextMain,
                    modifier = Modifier.semantics { heading() },
                )
                Text(text = subtitle, style = typography.labelMidMedium, color = colors.GrayChateau)
            }

            when (step) {
                ContactSheetStep.CONTACT -> Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    ContactField(label = "성함") {
                        PloCareTextField(
                            value = draft.name,
                            onValueChange = { draft = draft.copy(name = it) },
                            placeholder = "예) 홍길동",
                        )
                    }
                    ContactPhoneField(
                        digits = draft.phoneDigits,
                        onDigitsChange = { draft = draft.copy(phoneDigits = it) },
                        safeNumberBadge = true,
                    )
                    ContactAddressFields(
                        address = draft.address,
                        onAddressChange = { draft = draft.withTypedAddress(it) },
                        addressDetail = draft.addressDetail,
                        onAddressDetailChange = { draft = draft.copy(addressDetail = it) },
                        onSearchAddress = onSearchAddress,
                    )
                }

                ContactSheetStep.AGREEMENT -> Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(text = "서비스 이용 동의", style = typography.labelMid, color = colors.TextMain)
                        ContactConsentRows(
                            draft = draft,
                            onConsentChange = { consent, agreed -> draft = draft.withConsent(consent, agreed) },
                            onOpenTerms = onOpenTerms,
                        )
                    }
                    ContactSignatureField(state = signature, padHeight = 120.dp)
                    ContactNoteField(
                        label = "특이사항",
                        note = draft.note,
                        onNoteChange = { draft = draft.copy(note = it) },
                        showCounter = false,
                        optional = true,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (step) {
                    ContactSheetStep.CONTACT -> {
                        PloCareButton(
                            text = "나중에",
                            onClick = onDismiss,
                            variant = PloCareButtonVariant.Secondary,
                            modifier = Modifier.weight(1f),
                        )
                        PloCareButton(
                            text = "다음",
                            onClick = { step = ContactSheetStep.AGREEMENT },
                            enabled = draft.hasContactBasics(requireName = true),
                            modifier = Modifier.weight(1f),
                        )
                    }

                    ContactSheetStep.AGREEMENT -> {
                        PloCareButton(
                            text = "이전",
                            onClick = { step = ContactSheetStep.CONTACT },
                            variant = PloCareButtonVariant.Secondary,
                            modifier = Modifier.weight(1f),
                        )
                        PloCareButton(
                            text = "동의하고 저장",
                            onClick = { onSave(draft) },
                            enabled = draft.hasRequiredAgreement(signature.isSigned),
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
