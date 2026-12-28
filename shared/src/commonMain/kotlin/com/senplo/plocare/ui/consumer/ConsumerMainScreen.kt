package com.senplo.plocare.ui.consumer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.domain.filter.DashboardSnapshot
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.SamplePricingPolicy
import com.senplo.plocare.navigation.ConsumerTabItem
import com.senplo.plocare.notification.ReplacementReminders
import com.senplo.plocare.ui.components.PloCareBottomBar
import com.senplo.plocare.ui.components.PloCareButton
import com.senplo.plocare.ui.components.PloCareBottomBarItem
import com.senplo.plocare.ui.consumer.dashboard.HomeDashboardScreen
import com.senplo.plocare.ui.consumer.dashboard.NoPurifierScreen
import com.senplo.plocare.ui.consumer.filtercare.FilterCareScreen
import com.senplo.plocare.ui.consumer.mypage.ContactStatus
import com.senplo.plocare.ui.consumer.mypage.MyPageScreen
import com.senplo.plocare.ui.consumer.mypage.VisitSummary
import com.senplo.plocare.ui.consumer.waterreport.WaterReportScreen
import com.senplo.plocare.ui.settings.PurifierAdder
import com.senplo.plocare.ui.theme.PloCareColor
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.launch
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import org.jetbrains.compose.resources.painterResource
import plocare.shared.generated.resources.Res
import plocare.shared.generated.resources.gnb_dashboard
import plocare.shared.generated.resources.gnb_filter
import plocare.shared.generated.resources.gnb_mypage
import plocare.shared.generated.resources.gnb_report

@Composable
fun ConsumerMainScreen(
    currentTab: ConsumerTabItem,
    onTabChange: (ConsumerTabItem) -> Unit,
    filterCareTargetIds: List<String>,
    onFilterCareTargetIdsChange: (List<String>) -> Unit,
    /** Null when no purifier is registered. */
    snapshot: DashboardSnapshot?,
    devices: List<PurifierDevice>,
    now: Instant,
    onSelectDevice: (String) -> Unit,
    onRefreshTelemetry: suspend () -> Unit,
    onRemoveDevice: suspend (String) -> String?,
    onRenameDevice: suspend (id: String, name: String) -> String?,
    onRecordReplacement: suspend (filterIds: List<String>, replacedOn: LocalDate?) -> String?,
    undoLastReplacement: () -> (suspend () -> String?)? = { null },
    loadState: DeviceLoadState = DeviceLoadState.Ready,
    /** Shows the Figma sample prices and subscription. */
    isSample: Boolean = false,
    /** Null when the platform shows no notifications. */
    reminders: ReplacementReminders? = null,
    /** Starts the settings wizard for a new purifier; null on sample data. */
    onAddPurifier: PurifierAdder? = null,
    account: AppSession? = null,
    contactStatus: ContactStatus = ContactStatus.MISSING,
    visitSummary: VisitSummary = VisitSummary.None,
    onBookVisit: (List<String>) -> Unit = {},
    onOpenPurchase: (List<String>) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenDeviceSettings: (deviceId: String) -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenContactAddress: () -> Unit = {},
    onOpenHistory: () -> Unit = {},
    onOpenFaq: () -> Unit = {},
    onOpenInquiry: () -> Unit = {},
) {
    // Figma GNB/customer (74:878)
    val tabItems = ConsumerTabItem.entries.map { tab ->
        PloCareBottomBarItem(id = tab, label = tab.title, icon = painterResource(tab.iconResource()))
    }

    Scaffold(
        containerColor = PloCareColor.Background,
        bottomBar = {
            PloCareBottomBar(
                items = tabItems,
                selectedId = currentTab,
                onSelect = onTabChange,
            )
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            val listKnown = loadState == DeviceLoadState.Ready || (loadState as? DeviceLoadState.Failed)?.keepsEmptyList == true
            if (devices.isEmpty() && !listKnown && currentTab != ConsumerTabItem.MY_PAGE) {
                DeviceLoadContent(loadState, onRetry = onRefreshTelemetry)
                return@Box
            }
            when (currentTab) {
                ConsumerTabItem.DASHBOARD -> HomeDashboardScreen(
                    devices = devices,
                    snapshot = snapshot,
                    now = now,
                    onSelectDevice = onSelectDevice,
                    onRefreshTelemetry = onRefreshTelemetry,
                    onRequestReplacement = { filterIds ->
                        onFilterCareTargetIdsChange(filterIds)
                        onTabChange(ConsumerTabItem.FILTER_CARE)
                    },
                    onOpenDeviceSettings = onOpenSettings,
                    onRemoveDevice = onRemoveDevice,
                    onRenameDevice = onRenameDevice,
                    loadState = loadState,
                    onAddPurifier = onAddPurifier,
                )
                // Figma has no not-registered Filter/Report frames; they reuse the Dashboard one (459:1812).
                ConsumerTabItem.FILTER_CARE -> if (snapshot == null) {
                    NoPurifierScreen(onAddPurifier, loadState)
                } else {
                    FilterCareScreen(
                        snapshot = snapshot,
                        preselectedFilterIds = filterCareTargetIds,
                        onBookVisit = onBookVisit,
                        onOpenPurchase = onOpenPurchase,
                        onOpenSettings = onOpenSettings,
                        undoLastReplacement = undoLastReplacement,
                        pricingPolicy = if (isSample) SamplePricingPolicy() else null,
                        onRecordReplacement = { filterIds, replacedOn ->
                            val failure = onRecordReplacement(filterIds, replacedOn)
                            // The replaced filters are no longer what the user came here to replace.
                            if (failure == null) onFilterCareTargetIdsChange(emptyList())
                            failure
                        },
                    )
                }
                ConsumerTabItem.WATER_REPORT -> if (snapshot == null) {
                    NoPurifierScreen(onAddPurifier, loadState)
                } else {
                    WaterReportScreen(snapshot = snapshot)
                }
                ConsumerTabItem.MY_PAGE -> MyPageScreen(
                    devices = devices,
                    onOpenDeviceSettings = onOpenDeviceSettings,
                    onOpenProfile = onOpenProfile,
                    onOpenContactAddress = onOpenContactAddress,
                    onBookVisit = { onBookVisit(emptyList()) },
                    onOpenHistory = onOpenHistory,
                    onOpenFaq = onOpenFaq,
                    onOpenInquiry = onOpenInquiry,
                    onAddPurifier = onAddPurifier,
                    account = account,
                    contactStatus = contactStatus,
                    visitSummary = visitSummary,
                    reminders = reminders,
                )
            }
        }
    }
}

/** First load of the server's purifiers; Figma has no frame for it. */
@Composable
internal fun DeviceLoadContent(state: DeviceLoadState, onRetry: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    var retrying by remember { mutableStateOf(false) }
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        if (state is DeviceLoadState.Failed && !retrying) {
            Text(
                text = state.message,
                style = PloCareTheme.typography.bodyLarge,
                color = PloCareColor.Black60Body,
                textAlign = TextAlign.Center,
            )
            PloCareButton(
                text = "다시 시도",
                onClick = {
                    scope.launch {
                        retrying = true
                        onRetry()
                        retrying = false
                    }
                },
            )
        } else {
            CircularProgressIndicator(color = PloCareColor.GradientMain)
        }
    }
}

private fun ConsumerTabItem.iconResource() = when (this) {
    ConsumerTabItem.DASHBOARD -> Res.drawable.gnb_dashboard
    ConsumerTabItem.FILTER_CARE -> Res.drawable.gnb_filter
    ConsumerTabItem.WATER_REPORT -> Res.drawable.gnb_report
    ConsumerTabItem.MY_PAGE -> Res.drawable.gnb_mypage
}
