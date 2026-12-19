package com.senplo.plocare.ui.consumer.mypage

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.senplo.plocare.address.AddressSearchView
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.consumer.support.SupportHeader
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme

/**
 * Full-screen Kakao postcode search behind `주소 검색`; Figma has no frame for the external page. Covers the screen that opens it; a window of its own would leave the system bars dimmed.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun AddressSearchDialog(onSelected: (address: String, postcode: String) -> Unit, onDismiss: () -> Unit) {
    BackHandler(onBack = onDismiss)
    Surface(modifier = Modifier.fillMaxSize(), color = PloCareColor.White) {
        Column(modifier = Modifier.systemBarsPadding().imePadding()) {
            SupportHeader(title = "주소 검색", onBack = onDismiss)
            AddressSearchView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                onSelected = onSelected,
                fallback = {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    ) {
                        Text(
                            text = "지금은 주소 검색을 쓸 수 없어요.\n주소를 직접 입력해 주세요.",
                            style = PloCareTheme.typography.bodyLarge,
                            color = PloCareColor.Black60Body,
                            textAlign = TextAlign.Center,
                        )
                        PloCareButton(text = "직접 입력하기", onClick = onDismiss)
                    }
                },
            )
        }
    }
}
