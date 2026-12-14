package com.senplo.plocare.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.senplo.plocare.domain.filter.DashboardSnapshot
import com.senplo.plocare.domain.filter.buildDashboardSnapshot
import com.senplo.plocare.ui.consumer.ConsumerDeviceSession
import com.senplo.plocare.ui.consumer.ConsumerMainScreen
import com.senplo.plocare.ui.consumer.filtercare.FilterPurchaseScreen
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestScreen
import com.senplo.plocare.ui.consumer.filtercare.decodeVisitFilterIds
import com.senplo.plocare.ui.consumer.filtercare.encodeVisitFilterIds
import com.senplo.plocare.ui.consumer.mypage.ContactAddressScreen
import com.senplo.plocare.ui.consumer.support.FaqScreen
import com.senplo.plocare.ui.consumer.support.InquiryScreen
import com.senplo.plocare.ui.consumer.support.MyInquiriesScreen
import com.senplo.plocare.ui.theme.AppAudience
import com.senplo.plocare.ui.theme.PloCareTheme

internal const val CONSUMER_TAB_KEY = "consumerTab"
internal const val CONSUMER_FILTER_IDS_KEY = "consumerFilterIds"
internal const val CONSUMER_DEVICE_ID_KEY = "consumerDeviceId"

fun NavGraphBuilder.consumerGraph(navController: NavHostController) {
    composable<Route.ConsumerMain> { entry ->
        val session = consumerDeviceSession(entry)
        val tabName by entry.savedStateHandle
            .getStateFlow(CONSUMER_TAB_KEY, ConsumerTabItem.DASHBOARD.name)
            .collectAsState()
        val filterIdsRaw by entry.savedStateHandle
            .getStateFlow(CONSUMER_FILTER_IDS_KEY, "")
            .collectAsState()
        val currentTab = runCatching { ConsumerTabItem.valueOf(tabName) }
            .getOrDefault(ConsumerTabItem.DASHBOARD)
        val devices by session.devices.collectAsState()
        val now by session.now.collectAsState()
        val snapshot = session.dashboardSnapshot()
        PloCareTheme(audience = AppAudience.USER) {
            ConsumerMainScreen(
                currentTab = currentTab,
                onTabChange = { entry.savedStateHandle[CONSUMER_TAB_KEY] = it.name },
                filterCareTargetIds = decodeVisitFilterIds(filterIdsRaw),
                onFilterCareTargetIdsChange = {
                    entry.savedStateHandle[CONSUMER_FILTER_IDS_KEY] = encodeVisitFilterIds(it)
                },
                snapshot = snapshot,
                devices = devices,
                now = now,
                onSelectDevice = session::select,
                onRefreshTelemetry = { session.refreshSelectedTelemetry() },
                onRemoveDevice = session::removeDevice,
                onBookVisit = { filterIds ->
                    // Visit care needs a purifier; with none registered the entry does nothing.
                    if (devices.isNotEmpty()) {
                        navController.navigate(Route.VisitRequest(encodeVisitFilterIds(filterIds))) {
                            launchSingleTop = true
                        }
                    }
                },
                onOpenPurchase = { filterIds ->
                    navController.navigate(Route.FilterPurchase(encodeVisitFilterIds(filterIds))) {
                        launchSingleTop = true
                    }
                },
                onOpenSettings = {
                    val selected = session.selectedDevice()
                    navController.navigate(
                        Route.DeviceSettings.consumer(selected.id, selected.nickname),
                    ) {
                        launchSingleTop = true
                    }
                },
                onOpenDeviceSettings = { deviceId ->
                    devices.find { it.id == deviceId }?.let { device ->
                        navController.navigate(Route.DeviceSettings.consumer(device.id, device.nickname)) {
                            launchSingleTop = true
                        }
                    }
                },
                onOpenContactAddress = {
                    navController.navigate(Route.ContactAddress) { launchSingleTop = true }
                },
                onOpenFaq = { navController.navigate(Route.Faq) { launchSingleTop = true } },
                onOpenInquiry = { navController.navigate(Route.Inquiry) { launchSingleTop = true } },
            )
        }
    }

    // Figma 12 1:1 문의 (120:721, 120:1157) and 13 FAQ (120:1591). Sending is not stored yet.
    composable<Route.Inquiry> {
        InquiryScreen(
            onBack = { navController.popBackStack() },
            onOpenMyInquiries = { navController.navigate(Route.MyInquiries) { launchSingleTop = true } },
            onSubmit = { navController.popBackStack() },
        )
    }

    composable<Route.MyInquiries> {
        MyInquiriesScreen(
            onBack = { navController.popBackStack() },
            onOpenFaq = { navController.navigate(Route.Faq) { launchSingleTop = true } },
        )
    }

    composable<Route.Faq> {
        FaqScreen(
            onBack = { navController.popBackStack() },
            onOpenInquiry = { navController.navigate(Route.Inquiry) { launchSingleTop = true } },
        )
    }

    // Figma 11 연락처·주소 (114:1721), from MyPage and the visit request. Saving is not persisted yet; it returns to the caller.
    composable<Route.ContactAddress> {
        ContactAddressScreen(
            onBack = { navController.popBackStack() },
            onSave = { navController.popBackStack() },
        )
    }

    composable<Route.VisitRequest> { entry ->
        val route = entry.toRoute<Route.VisitRequest>()
        val parent = navController.getBackStackEntry<Route.ConsumerMain>()
        val session = consumerDeviceSession(parent)
        val snapshot = session.dashboardSnapshot() ?: return@composable
        VisitRequestScreen(
            snapshot = snapshot,
            preselectedFilterIds = decodeVisitFilterIds(route.filterIds),
            onBack = { navController.popBackStack() },
            onRequested = { draft ->
                session.requestVisit(draft)
                parent.savedStateHandle[CONSUMER_TAB_KEY] = ConsumerTabItem.DASHBOARD.name
            },
            onSubmitted = { navController.popBackStack() },
            onChangeAddress = { navController.navigate(Route.ContactAddress) { launchSingleTop = true } },
        )
    }

    composable<Route.FilterPurchase> { entry ->
        val route = entry.toRoute<Route.FilterPurchase>()
        val parent = navController.getBackStackEntry<Route.ConsumerMain>()
        val session = consumerDeviceSession(parent)
        val snapshot = session.dashboardSnapshot() ?: return@composable
        FilterPurchaseScreen(
            snapshot = snapshot,
            preselectedFilterIds = decodeVisitFilterIds(route.filterIds),
            onBack = { navController.popBackStack() },
            onConfirmed = { navController.popBackStack() },
            // The model is set in the settings wizard (scan or manual selection).
            onChangeModel = {
                val device = session.selectedDevice()
                navController.navigate(Route.DeviceSettings.consumer(device.id, device.nickname)) {
                    launchSingleTop = true
                }
            },
        )
    }
}

@Composable
private fun consumerDeviceSession(owner: NavBackStackEntry): ConsumerDeviceSession =
    viewModel(viewModelStoreOwner = owner) {
        ConsumerDeviceSession(owner.savedStateHandle)
    }

/** Null when no purifier is registered. */
@Composable
private fun ConsumerDeviceSession.dashboardSnapshot(): DashboardSnapshot? {
    val devices by devices.collectAsState()
    val selectedId by selectedId.collectAsState()
    val now by now.collectAsState()
    val selected = devices.find { it.id == selectedId } ?: devices.firstOrNull()
    return remember(selected, now) {
        selected?.let { buildDashboardSnapshot(it, now, timeZone) }
    }
}
