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
import com.senplo.plocare.domain.filter.DashboardFixtures
import com.senplo.plocare.domain.filter.DashboardSnapshot
import com.senplo.plocare.domain.filter.buildDashboardSnapshot
import com.senplo.plocare.ui.partner.CustomerWorkspaceScreen
import com.senplo.plocare.ui.partner.PartnerCenterScreen
import com.senplo.plocare.ui.partner.PartnerMainScreen
import com.senplo.plocare.ui.partner.PartnerProfileEditScreen
import com.senplo.plocare.ui.partner.PartnerSession
import com.senplo.plocare.ui.partner.PartnerSettlementScreen
import com.senplo.plocare.ui.partner.SensorDiagnosticsScreen
import com.senplo.plocare.ui.partner.StockLogScreen
import com.senplo.plocare.ui.partner.WorkInformationScreen
import com.senplo.plocare.ui.partner.findPartnerVisit
import com.senplo.plocare.ui.partner.partnerVisitViews
import com.senplo.plocare.ui.theme.AppAudience
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.datetime.toLocalDateTime

internal const val PARTNER_TAB_KEY = "partnerTab"

fun NavGraphBuilder.partnerGraph(navController: NavHostController) {
    composable<Route.PartnerMain> { entry ->
        val session = partnerSession(entry)
        val tabName by entry.savedStateHandle
            .getStateFlow(PARTNER_TAB_KEY, PartnerTab.WORK.name)
            .collectAsState()
        val currentTab = runCatching { PartnerTab.valueOf(tabName) }
            .getOrDefault(PartnerTab.WORK)
        val visits by session.visits.collectAsState()
        val requests by session.requests.collectAsState()
        val devices by session.repository.devices.collectAsState()
        val stock by session.stock.collectAsState()
        val stockLog by session.stockLog.collectAsState()
        val now by session.now.collectAsState()
        val profile by session.profile.collectAsState()
        val daysOff by session.daysOff.collectAsState()
        val visitViews = remember(visits, devices, now) {
            partnerVisitViews(visits, devices, now, session.timeZone)
        }
        PloCareTheme(audience = AppAudience.PARTNER) {
            PartnerMainScreen(
                today = remember(now) { now.toLocalDateTime(session.timeZone).date },
                currentTab = currentTab,
                visitViews = visitViews,
                requests = requests,
                stock = stock,
                stockLog = stockLog,
                onAdjustStock = session::adjustStock,
                onSetStock = session::setStockQuantity,
                onAddStock = session::addStockItem,
                onMoveVisit = session::moveVisit,
                onConfirmRequest = session::confirmRequest,
                onTabChange = { entry.savedStateHandle[PARTNER_TAB_KEY] = it.name },
                onOpenCustomer = { customerId ->
                    navController.navigate(Route.CustomerWorkspace(customerId)) {
                        launchSingleTop = true
                    }
                },
                // Partners share the consumer 1:1 inquiry screen until a partner channel exists; with a server it only
                // says so, because the server has no Partner account.
                onOpenInquiry = { navController.navigate(Route.Inquiry) { launchSingleTop = true } },
                profile = profile,
                daysOff = daysOff,
                onSaveDaysOff = session::saveDaysOff,
                onConfirmArrival = session::confirmArrival,
                onProposeDate = session::proposeDate,
                onOpenStockLog = { navController.navigate(Route.StockLog) { launchSingleTop = true } },
                onOpenProfile = { navController.navigate(Route.PartnerProfileEdit) { launchSingleTop = true } },
                onOpenCenter = { navController.navigate(Route.PartnerCenter) { launchSingleTop = true } },
                onOpenSettlement = { navController.navigate(Route.PartnerSettlement) { launchSingleTop = true } },
                // The sample partner has no server session to end.
                onLogout = { navController.leaveForLogin() },
            )
        }
    }

    composable<Route.PartnerProfileEdit> {
        val session = partnerSession(navController.getBackStackEntry<Route.PartnerMain>())
        val profile by session.profile.collectAsState()
        PloCareTheme(audience = AppAudience.PARTNER) {
            PartnerProfileEditScreen(
                profile = profile,
                onBack = { navController.popBackStack() },
                onSave = {
                    session.saveProfile(it)
                    navController.popBackStack()
                },
            )
        }
    }

    composable<Route.PartnerCenter> {
        PloCareTheme(audience = AppAudience.PARTNER) {
            PartnerCenterScreen(
                onBack = { navController.popBackStack() },
                onOpenInquiry = { navController.navigate(Route.Inquiry) { launchSingleTop = true } },
            )
        }
    }

    composable<Route.PartnerSettlement> {
        val session = partnerSession(navController.getBackStackEntry<Route.PartnerMain>())
        val now by session.now.collectAsState()
        PloCareTheme(audience = AppAudience.PARTNER) {
            PartnerSettlementScreen(
                today = remember(now) { now.toLocalDateTime(session.timeZone).date },
                onBack = { navController.popBackStack() },
            )
        }
    }

    composable<Route.StockLog> {
        val session = partnerSession(navController.getBackStackEntry<Route.PartnerMain>())
        val now by session.now.collectAsState()
        val log by session.stockLog.collectAsState()
        PloCareTheme(audience = AppAudience.PARTNER) {
            StockLogScreen(
                today = remember(now) { now.toLocalDateTime(session.timeZone).date },
                log = log,
                onBack = { navController.popBackStack() },
            )
        }
    }

    composable<Route.CustomerWorkspace> { entry ->
        val route = entry.toRoute<Route.CustomerWorkspace>()
        val parent = navController.getBackStackEntry<Route.PartnerMain>()
        val session = partnerSession(parent)
        val visits by session.visits.collectAsState()
        val visit = findPartnerVisit(route.customerId, visits)
        val snapshot = session.workspaceSnapshot(route.customerId)
        PloCareTheme(audience = AppAudience.PARTNER) {
            CustomerWorkspaceScreen(
                customerId = route.customerId,
                visit = visit,
                snapshot = snapshot,
                onBack = { navController.popBackStack() },
                onOpenSettings = {
                    val device = session.deviceForVisit(route.customerId)
                    navController.navigate(
                        Route.DeviceSettings.partner(
                            customerId = route.customerId,
                            deviceId = device?.id ?: DashboardFixtures.KITCHEN_ID,
                            deviceNickname = device?.nickname.orEmpty(),
                        ),
                    ) {
                        launchSingleTop = true
                    }
                },
                onOpenWork = {
                    navController.navigate(Route.WorkInformation(route.customerId)) {
                        launchSingleTop = true
                    }
                },
                onOpenDiagnostics = {
                    navController.navigate(Route.SensorDiagnostics(route.customerId)) {
                        launchSingleTop = true
                    }
                },
            )
        }
    }

    composable<Route.SensorDiagnostics> { entry ->
        val route = entry.toRoute<Route.SensorDiagnostics>()
        val parent = navController.getBackStackEntry<Route.PartnerMain>()
        val session = partnerSession(parent)
        val visits by session.visits.collectAsState()
        val now by session.now.collectAsState()
        PloCareTheme(audience = AppAudience.PARTNER) {
            SensorDiagnosticsScreen(
                visit = findPartnerVisit(route.customerId, visits),
                snapshot = session.workspaceSnapshot(route.customerId),
                now = now,
                onBack = { navController.popBackStack() },
                onConfirmed = { navController.popBackStack() },
            )
        }
    }

    composable<Route.WorkInformation> { entry ->
        val route = entry.toRoute<Route.WorkInformation>()
        val parent = navController.getBackStackEntry<Route.PartnerMain>()
        val session = partnerSession(parent)
        val visits by session.visits.collectAsState()
        val workReports by session.workReports.collectAsState()
        PloCareTheme(audience = AppAudience.PARTNER) {
            WorkInformationScreen(
                visit = findPartnerVisit(route.customerId, visits),
                snapshot = session.workspaceSnapshot(route.customerId),
                completedReport = workReports[route.customerId],
                onBack = { navController.popBackStack() },
                onConfirmed = { draft ->
                    if (session.completeWork(route.customerId, draft)) {
                        navController.getBackStackEntry<Route.PartnerMain>()
                            .savedStateHandle[PARTNER_TAB_KEY] = PartnerTab.VISITS.name
                        navController.popBackStack<Route.PartnerMain>(inclusive = false)
                    }
                },
            )
        }
    }
}

@Composable
private fun partnerSession(owner: NavBackStackEntry): PartnerSession =
    viewModel(viewModelStoreOwner = owner) {
        PartnerSession(owner.savedStateHandle)
    }

@Composable
private fun PartnerSession.workspaceSnapshot(customerId: String): DashboardSnapshot? {
    val devices by repository.devices.collectAsState()
    val visits by visits.collectAsState()
    val now by now.collectAsState()
    val visit = findPartnerVisit(customerId, visits)
    val device = devices.find { it.id == visit?.deviceId }
    return remember(device, now) {
        device?.let { buildDashboardSnapshot(it, now, timeZone) }
    }
}
