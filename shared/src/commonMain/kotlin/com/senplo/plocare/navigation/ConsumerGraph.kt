package com.senplo.plocare.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import com.senplo.plocare.auth.rememberGoogleAuthService
import com.senplo.plocare.di.replacementReminders
import com.senplo.plocare.domain.filter.DashboardSnapshot
import com.senplo.plocare.domain.filter.PurifierDevice
import com.senplo.plocare.domain.filter.buildDashboardSnapshot
import com.senplo.plocare.ui.consumer.AccountServer
import com.senplo.plocare.network.ApiException
import com.senplo.plocare.network.PloCareApi
import com.senplo.plocare.network.PurifierServer
import com.senplo.plocare.network.PurifierSetup
import com.senplo.plocare.network.RegistrationProgress
import com.senplo.plocare.network.RegistrationStore
import com.senplo.plocare.network.serverFailureMessage
import com.senplo.plocare.ui.consumer.ConsumerDeviceSession
import com.senplo.plocare.ui.consumer.ConsumerMainScreen
import com.senplo.plocare.ui.consumer.DeviceLoadContent
import com.senplo.plocare.ui.consumer.DeviceLoadState
import com.senplo.plocare.ui.consumer.RemoteContent
import com.senplo.plocare.ui.consumer.RemoteState
import com.senplo.plocare.ui.consumer.filtercare.FilterPurchaseScreen
import com.senplo.plocare.ui.consumer.filtercare.VisitRequestScreen
import com.senplo.plocare.ui.consumer.filtercare.decodeVisitFilterIds
import com.senplo.plocare.ui.consumer.filtercare.encodeVisitFilterIds
import com.senplo.plocare.ui.consumer.filtercare.openVisit
import com.senplo.plocare.ui.consumer.mypage.ContactAddressScreen
import com.senplo.plocare.ui.consumer.mypage.ContactConsent
import com.senplo.plocare.ui.consumer.mypage.ProfileEditScreen
import com.senplo.plocare.ui.consumer.mypage.ReplacementHistoryScreen
import com.senplo.plocare.ui.consumer.mypage.contactStatus
import com.senplo.plocare.ui.consumer.mypage.visitSummary
import com.senplo.plocare.ui.consumer.support.FaqScreen
import com.senplo.plocare.ui.consumer.support.InquiryScreen
import com.senplo.plocare.ui.consumer.support.MyInquiriesScreen
import com.senplo.plocare.ui.consumer.support.PartnerInquiryScreen
import com.senplo.plocare.ui.consumer.support.SupportPage
import com.senplo.plocare.ui.consumer.support.TermsDocument
import com.senplo.plocare.ui.consumer.support.TermsScreen
import com.senplo.plocare.ui.consumer.valueOrNull
import com.senplo.plocare.ui.settings.PurifierAdder
import com.senplo.plocare.ui.theme.AppAudience
import com.senplo.plocare.ui.theme.PloCareTheme
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.Uuid

internal const val CONSUMER_TAB_KEY = "consumerTab"
internal const val CONSUMER_FILTER_IDS_KEY = "consumerFilterIds"
internal const val CONSUMER_DEVICE_ID_KEY = "consumerDeviceId"

internal const val PURIFIER_GONE_MESSAGE = "이 정수기를 찾을 수 없어요. 다른 휴대폰에서 지웠을 수 있어요."

fun NavGraphBuilder.consumerGraph(navController: NavHostController, api: PloCareApi? = null) {
    composable<Route.ConsumerMain> { entry ->
        val session = viewModel<ConsumerDeviceSession>(entry, factory = consumerSessionFactory(entry, api))
        if (api != null) session.ReadWhenShown(api)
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
        val loadState by session.loadState.collectAsState()
        val contact by session.account.contact.collectAsState()
        val visits = session.account.visits?.collectAsState()?.value
        val account = api?.sessions?.session?.collectAsState()?.value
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
                onRefreshTelemetry = { session.refresh() },
                onRemoveDevice = session::removeDevice,
                onRenameDevice = session::renameDevice,
                onRecordReplacement = session::replaceFilters,
                undoLastReplacement = session::undoLastReplacement,
                loadState = loadState,
                isSample = api == null,
                reminders = session.reminders,
                onAddPurifier = navController.rememberPurifierAdder(session),
                account = account,
                contactStatus = contactStatus(contact),
                visitSummary = visitSummary(visits),
                onBookVisit = { filterIds ->
                    if (devices.isNotEmpty()) {
                        // A purifier takes one open visit at a time, so an open one is shown instead of a new form.
                        val purifierId = session.selectedDevice().id
                        // Keeps the choice, so a restored request never moves on to another purifier.
                        session.select(purifierId)
                        val open = visits?.valueOrNull?.openVisit(purifierId)
                        navController.navigate(
                            if (open == null) Route.VisitRequest(encodeVisitFilterIds(filterIds)) else Route.ReplacementHistory,
                        ) { launchSingleTop = true }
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
                onOpenProfile = { navController.navigate(Route.ProfileEdit) { launchSingleTop = true } },
                onOpenContactAddress = {
                    navController.navigate(Route.ContactAddress) { launchSingleTop = true }
                },
                onOpenHistory = {
                    navController.navigate(Route.ReplacementHistory) { launchSingleTop = true }
                },
                onOpenFaq = { navController.navigate(Route.Faq) { launchSingleTop = true } },
                onOpenInquiry = { navController.navigate(Route.Inquiry) { launchSingleTop = true } },
            )
        }
    }

    // Figma 12 1:1 문의 (120:721, 120:1157) and 13 FAQ (120:1591).
    // A Partner opens them too, without a Consumer session; one that is stored on the phone is not theirs.
    composable<Route.Inquiry> { entry ->
        val session = navController.rememberConsumerSessionOrNull(entry, api)
        if (session == null && api != null) {
            PartnerInquiryScreen(onBack = { navController.popBackStack() }, onOpenTerms = navController::openTerms)
            return@composable
        }
        InquiryScreen(
            onBack = { navController.popBackStack() },
            onOpenMyInquiries = { navController.navigate(Route.MyInquiries) { launchSingleTop = true } },
            onSubmit = { category, content -> session?.account?.sendInquiry(category, content) },
            // The list shows that the inquiry arrived.
            onSent = {
                navController.navigate(Route.MyInquiries) {
                    popUpTo<Route.Inquiry> { inclusive = true }
                    launchSingleTop = true
                }
            },
        )
    }

    composable<Route.MyInquiries> { entry ->
        val session = navController.rememberConsumerSessionOrNull(entry, api)
        val inquiries = session?.account?.inquiries?.collectAsState()?.value
        val scope = rememberCoroutineScope()
        // Runs on every return, so a new answer shows.
        LaunchedEffect(session) { session?.account?.loadInquiries() }
        MyInquiriesScreen(
            inquiries = inquiries,
            onRetry = { scope.launch { session?.account?.loadInquiries() } },
            onWrite = { navController.navigate(Route.Inquiry) { launchSingleTop = true } },
            onBack = { navController.popBackStack() },
            onOpenFaq = { navController.navigate(Route.Faq) { launchSingleTop = true } },
            onOpenTerms = { navController.openTerms(TermsDocument.SERVICE) },
            onOpenPrivacy = { navController.openTerms(TermsDocument.PRIVACY) },
        )
    }

    composable<Route.Faq> {
        FaqScreen(
            onBack = { navController.popBackStack() },
            onOpenInquiry = { navController.navigate(Route.Inquiry) { launchSingleTop = true } },
        )
    }

    // Figma 11 연락처·주소 (114:1721), from MyPage, the profile, and the visit request.
    composable<Route.ContactAddress> { entry ->
        val session = navController.rememberConsumerSession(entry, api)
        val contact by session.account.contact.collectAsState()
        session.ReadContact()
        val account = api?.sessions?.session?.collectAsState()?.value
        // The form keeps its first values, also when a save changes the contact while the screen leaves.
        var saved by remember(entry) { mutableStateOf(contact) }
        if (saved !is RemoteState.Ready) saved = contact
        val scope = rememberCoroutineScope()
        val ready = saved as? RemoteState.Ready
        if (ready == null) {
            SupportPage(title = "연락처 • 주소 등록", onBack = { navController.popBackStack() }) {
                RemoteContent(saved, onRetry = { scope.launch { session.account.loadContact() } }) {}
            }
            return@composable
        }
        ContactAddressScreen(
            saved = ready.value,
            defaultName = account?.displayName.orEmpty(),
            onBack = { navController.popBackStack() },
            onSave = session.account::saveContact,
            onDelete = session.account::deleteContact,
            onFinished = { navController.popBackStack() },
            onOpenTerms = { consent ->
                navController.openTerms(
                    when (consent) {
                        ContactConsent.PRIVACY -> TermsDocument.PRIVACY_CONSENT
                        ContactConsent.PARTNER_SHARING -> TermsDocument.PARTNER_CONSENT
                    },
                )
            },
        )
    }

    composable<Route.ReplacementHistory> { entry ->
        val session = navController.rememberConsumerSession(entry, api)
        val devices by session.devices.collectAsState()
        val scope = rememberCoroutineScope()
        LaunchedEffect(session) { session.account.loadVisits() }
        ReplacementHistoryScreen(
            devices = devices,
            visits = session.account.visits?.collectAsState()?.value,
            onRetryVisits = { scope.launch { session.account.loadVisits() } },
            onCancelVisit = session.account::cancelVisit,
            onUndoReplacement = session::undoReplacement,
            onBack = { navController.popBackStack() },
            onRefresh = {
                session.refresh()
                (session.loadState.value as? DeviceLoadState.Failed)?.message
            },
        )
    }

    composable<Route.Terms> { entry ->
        val name = entry.toRoute<Route.Terms>().document
        TermsScreen(
            document = TermsDocument.entries.find { it.name == name } ?: TermsDocument.SERVICE,
            onBack = { navController.popBackStack() },
        )
    }

    composable<Route.ProfileEdit> { entry ->
        val session = navController.rememberConsumerSession(entry, api)
        val contact by session.account.contact.collectAsState()
        val account = api?.sessions?.session?.collectAsState()?.value
        // The session ends before this screen leaves; keep the sample profile from flashing meanwhile.
        if (api != null && account == null) return@composable
        session.ReadContact()
        val google = rememberGoogleAuthService()
        ProfileEditScreen(
            account = account,
            contact = contact.valueOrNull,
            onBack = { navController.popBackStack() },
            onSave = { name ->
                api?.sessions?.rename(name)
                navController.popBackStack()
            },
            onChangeContact = { navController.navigate(Route.ContactAddress) { launchSingleTop = true } },
            // Ending the session leaves this screen, so the rest must not be cancelled with it.
            onLogout = {
                withContext(NonCancellable) {
                    if (api == null) {
                        navController.leaveForLogin()
                    } else {
                        api.signOut()
                        google.signOut()
                    }
                }
            },
            onDeleteAccount = {
                withContext(NonCancellable) {
                    try {
                        if (api == null) {
                            navController.leaveForLogin()
                        } else {
                            api.deleteAccount()
                            google.signOut()
                        }
                        null
                    } catch (e: ApiException) {
                        e.serverFailureMessage()
                    }
                }
            },
            // Subscriptions exist only as the Figma sample, which belongs to the sample profile.
            hasSubscription = api == null,
            onOpenSubscription = { navController.popBackStack() },
        )
    }

    composable<Route.VisitRequest> { entry ->
        val route = entry.toRoute<Route.VisitRequest>()
        val parent = remember(entry) { navController.getBackStackEntry<Route.ConsumerMain>() }
        val session = navController.rememberConsumerSession(entry, api)
        val contact by session.account.contact.collectAsState()
        session.ReadDevices()
        val devices by session.devices.collectAsState()
        val selectedId by session.selectedId.collectAsState()
        val loadState by session.loadState.collectAsState()
        // Not the first purifier in place of a removed one: the request would be for another purifier.
        val snapshot = session.snapshotOf(
            if (selectedId.isEmpty()) devices.firstOrNull() else devices.find { it.id == selectedId },
        )
        if (snapshot == null) {
            SupportPage(title = "방문 케어 예약", onBack = { navController.popBackStack() }) {
                DeviceLoadContent(
                    if (loadState == DeviceLoadState.Ready) DeviceLoadState.Failed(PURIFIER_GONE_MESSAGE) else loadState,
                    onRetry = { session.refresh() },
                )
            }
            return@composable
        }
        session.ReadContact()
        VisitRequestScreen(
            snapshot = snapshot,
            preselectedFilterIds = decodeVisitFilterIds(route.filterIds),
            onBack = { navController.popBackStack() },
            contact = contact,
            isSample = api == null,
            onRequest = session::requestVisit,
            onSubmitted = {
                if (api == null) parent.savedStateHandle[CONSUMER_TAB_KEY] = ConsumerTabItem.DASHBOARD.name
                navController.popBackStack()
            },
            onOpenVisits = {
                navController.navigate(Route.ReplacementHistory) {
                    popUpTo<Route.VisitRequest> { inclusive = true }
                    launchSingleTop = true
                }
            },
            onChangeAddress = { navController.navigate(Route.ContactAddress) { launchSingleTop = true } },
        )
    }

    composable<Route.FilterPurchase> { entry ->
        val route = entry.toRoute<Route.FilterPurchase>()
        val session = navController.rememberConsumerSession(entry, api)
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
            onAddPurifier = navController.rememberPurifierAdder(session),
        )
    }
}

/** Null on sample data, where no purifier can be added. */
@Composable
private fun NavHostController.rememberPurifierAdder(session: ConsumerDeviceSession): PurifierAdder? =
    remember(session) {
        session.catalog?.let { catalog ->
            PurifierAdder(catalog) { nickname, modelCode ->
                navigate(Route.DeviceSettings.consumer(NEW_PURIFIER_ID, nickname, modelCode)) { launchSingleTop = true }
            }
        }
    }

private fun NavHostController.openTerms(document: TermsDocument) =
    navigate(Route.Terms(document.name)) { launchSingleTop = true }

private fun consumerSessionFactory(owner: NavBackStackEntry, api: PloCareApi?) = viewModelFactory {
    initializer {
        ConsumerDeviceSession(
            owner.savedStateHandle,
            server = api?.let(::PurifierServer),
            accountServer = api?.let(::AccountServer),
            reminders = api?.let { replacementReminders() },
        )
    }
}

/**
 * The session of the Consumer main screen for a screen above it. Looked up once per [entry]: signing out pops the
 * main screen while the screen above still animates out, and a second lookup would then throw.
 */
@Composable
internal fun NavHostController.rememberConsumerSession(entry: NavBackStackEntry, api: PloCareApi?): ConsumerDeviceSession =
    remember(entry) {
        val owner = getBackStackEntry<Route.ConsumerMain>()
        ViewModelProvider.create(owner, consumerSessionFactory(owner, api))[ConsumerDeviceSession::class]
    }

/** [rememberConsumerSession] for a screen that a Partner opens too; null there. */
@Composable
private fun NavHostController.rememberConsumerSessionOrNull(entry: NavBackStackEntry, api: PloCareApi?): ConsumerDeviceSession? {
    val forConsumer = remember(entry) { showsConsumer() }
    return if (forConsumer) rememberConsumerSession(entry, api) else null
}

/**
 * Reads everything the main screen shows, once for each time it appears: on every return to this screen, so a finished
 * wizard shows its purifier, and on every return to the app, so the usage is not the one from before.
 */
@Composable
private fun ConsumerDeviceSession.ReadWhenShown(api: PloCareApi) {
    val scope = rememberCoroutineScope()
    var entered by remember(this) { mutableStateOf(false) }
    // Also runs when the screen enters while it is started already.
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        // PloCareNavHost leaves this screen when the session expired; the order of the two effects is not fixed.
        if (api.sessions.current() == null) return@LifecycleEventEffect
        val isReturn = entered
        entered = true
        scope.launch { if (isReturn) refreshOnReturn() else refresh() }
        scope.launch { account.loadContact() }
        scope.launch { account.loadVisits() }
    }
}

/**
 * Reads the purifiers until they arrive. Android can restore a screen above the main screen after it ended the app;
 * the main screen, which reads the list, is then not shown.
 */
@Composable
private fun ConsumerDeviceSession.ReadDevices(retryAfter: Duration = 5.seconds) {
    LaunchedEffect(this) {
        while (loadState.value != DeviceLoadState.Ready) {
            refresh()
            if (loadState.value != DeviceLoadState.Ready) delay(retryAfter)
        }
    }
}

/** Reads the contact for a restored screen, as [ReadDevices] does for the purifiers; a failure waits for the user. */
@Composable
private fun ConsumerDeviceSession.ReadContact() {
    LaunchedEffect(this) {
        if (account.contact.value !is RemoteState.Ready) account.loadContact()
    }
}

/**
 * The purifier with this [id], also when the list arrives later ([ReadDevices]).
 * A purifier that is not registered yet is in no list, so nothing is read for it.
 */
@Composable
internal fun ConsumerDeviceSession.loadedDevice(id: String, retryAfter: Duration = 5.seconds): PurifierDevice? {
    if (id == NEW_PURIFIER_ID) return null
    ReadDevices(retryAfter)
    val devices by devices.collectAsState()
    return devices.find { it.id == id }
}

/** What the settings wizard works on: [context] names the purifier, [purifier] is it as the server has it. */
internal class SetupTarget(
    val context: Route.DeviceSettings,
    val purifier: PurifierDevice?,
    val load: DeviceLoadState,
    /** Reads [purifier] again after a failure. */
    val retry: suspend () -> Unit,
    val server: PurifierSetup,
)

/** One opened wizard and its progress, saved with the screen. Nothing is drawn from it, so it is no Compose state. */
private class WizardRun(val id: String, var progress: RegistrationProgress = RegistrationProgress()) {
    companion object {
        val Saver = listSaver<WizardRun, String?>(
            save = { run -> run.progress.let { listOf(run.id, it.key, it.createdId, it.obsoleteId) } },
            restore = { (id, key, createdId, obsoleteId) -> WizardRun(id!!, RegistrationProgress(key, createdId, obsoleteId)) },
        )
    }
}

/**
 * The target of the wizard at [route]. A new purifier gets its ID while the wizard runs. When the wizard starts again
 * after that (Android restored it, the phone was rotated, or the flow test closed), it goes on with that purifier
 * instead of registering another one. When the server no longer lists it for this account, the wizard is for a new one.
 * A registration without an answer goes on with its key: the wizard still is for a new purifier then (PurifierSetup.save).
 *
 * The saved screen state can be older than the progress, because a registration goes on in the background. So
 * [registrations] counts first when it knows this wizard run.
 */
@Composable
internal fun ConsumerDeviceSession.setupTarget(
    route: Route.DeviceSettings,
    api: PloCareApi,
    registrations: RegistrationStore?,
    retryAfter: Duration = 5.seconds,
): SetupTarget {
    val run = rememberSaveable(saver = WizardRun.Saver) { WizardRun(Uuid.random().toString()) }
    fun keep(progress: RegistrationProgress) {
        registrations?.save(run.id, progress)
        run.progress = progress
    }
    remember { registrations?.open(run.id)?.let { run.progress = it } }
    // Only a purifier of an earlier start: in the same run another model can still replace it (PurifierSetup.save).
    val earlierId = remember { run.progress.createdId }
    val server = remember(this) {
        PurifierSetup(api, progress = run.progress, onProgress = ::keep)
    }
    if (earlierId == null) {
        val load by loadState.collectAsState()
        return SetupTarget(route, loadedDevice(route.deviceId, retryAfter), load, { refresh() }, server)
    }

    // The session can still have a list from before the registration, so only a read of this start counts.
    var load by remember { mutableStateOf<DeviceLoadState>(DeviceLoadState.Loading) }
    var purifier by remember { mutableStateOf<PurifierDevice?>(null) }
    suspend fun read() {
        refresh()
        // The automatic and the manual retry can overlap; the first success stays.
        if (load == DeviceLoadState.Ready) return
        val result = loadState.value
        if (result == DeviceLoadState.Ready) {
            purifier = repository.device(earlierId)
            if (purifier == null) keep(run.progress.copy(createdId = null))
        }
        load = result
    }
    LaunchedEffect(this) {
        while (load != DeviceLoadState.Ready) {
            read()
            if (load != DeviceLoadState.Ready) delay(retryAfter)
        }
    }
    if (load == DeviceLoadState.Ready && purifier == null) return SetupTarget(route, null, load, ::read, server)
    return SetupTarget(
        // The registered purifier has its model. The wizard would show the ID in place of a missing name.
        context = route.copy(
            deviceId = earlierId,
            deviceNickname = route.deviceNickname.ifBlank { "새 정수기" },
            modelCode = "",
        ),
        purifier = purifier,
        load = load,
        retry = ::read,
        server = server,
    )
}

/** Null when no purifier is registered. */
@Composable
private fun ConsumerDeviceSession.dashboardSnapshot(): DashboardSnapshot? {
    val devices by devices.collectAsState()
    val selectedId by selectedId.collectAsState()
    return snapshotOf(devices.find { it.id == selectedId } ?: devices.firstOrNull())
}

@Composable
private fun ConsumerDeviceSession.snapshotOf(device: PurifierDevice?): DashboardSnapshot? {
    val now by now.collectAsState()
    return remember(device, now) {
        device?.let { buildDashboardSnapshot(it, now, timeZone) }
    }
}
