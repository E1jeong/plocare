package com.senplo.plocare.ui.consumer.support

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.senplo.plocare.ui.components.PloCareToastHost
import com.senplo.plocare.ui.components.rememberToastState
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme

/** Terms view (draft 558:2532), shared by every document of [TermsDocument]. */
@Composable
internal fun TermsScreen(document: TermsDocument, onBack: () -> Unit) {
    val colors = PloCareColor
    val typography = PloCareTheme.typography
    val toast = rememberToastState()

    Box(modifier = Modifier.fillMaxSize().background(colors.Background).statusBarsPadding()) {
        Column(modifier = Modifier.fillMaxSize()) {
            SupportHeader(title = document.title, onBack = onBack)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (document.effectiveDate != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "시행일 ${document.effectiveDate}",
                            style = typography.labelMidMedium,
                            color = colors.Black50Muted,
                        )
                        Text(
                            text = "이전 약관",
                            style = typography.labelMidMedium,
                            color = colors.Primary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .clickable(role = Role.Button) { toast.show("이전 약관이 없어요") },
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.White, RoundedCornerShape(12.dp))
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    document.articles.forEach { article ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = article.title,
                                style = typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = colors.TextMain,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                text = article.body,
                                style = typography.bodyMid.copy(lineHeight = 22.sp),
                                color = colors.Black60Body,
                            )
                        }
                    }
                }
                Text(
                    text = "예시 문구 • 실제 약관은 법무 검토 후 확정",
                    style = typography.labelMidMedium,
                    color = colors.Black50Muted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.Black0Surface, RoundedCornerShape(8.dp))
                        .padding(12.dp),
                )
            }
        }
        PloCareToastHost(
            state = toast,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 30.dp),
        )
    }
}
