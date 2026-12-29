package com.senplo.plocare.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.senplo.plocare.di.registrationStore
import com.senplo.plocare.di.sensorCodeStore
import com.senplo.plocare.network.PloCareApi
import com.senplo.plocare.network.RegistrationStore
import com.senplo.plocare.network.toRequest
import com.senplo.plocare.sensor.SensorCodeStore
import com.senplo.plocare.ui.consumer.DeviceLoadState
import com.senplo.plocare.ui.login.LoginScreen
import com.senplo.plocare.ui.login.PartnerSignupScreen
import com.senplo.plocare.ui.settings.CompletedSettingsStore
import com.senplo.plocare.ui.settings.FlowTestScreen
import com.senplo.plocare.ui.settings.flowTestShowsAmount
import com.senplo.plocare.ui.settings.SettingsWizardScreen
import com.senplo.plocare.ui.settings.StoredSensorCodes
import com.senplo.plocare.ui.settings.settingsKey
import com.senplo.plocare.ui.splash.SplashScreen
import com.senplo.plocare.ui.theme.AppAudience
import com.senplo.plocare.ui.theme.PloCareTheme

@Composable
fun PloCareNavHost(
    navController: NavHostController = rememberNavController(),
    audience: AppAudience = AppAudience.USER,
    onAudienceChange: (AppAudience) -> Unit = {},
    api: PloCareApi? = null,
    registrations: RegistrationStore? = remember { registrationStore() },
    sensorCodes: SensorCodeStore? = remember { sensorCodeStore() },
) {
    // The process can outlive its activity or wait in the background, and with it a session that expired meanwhile.
    // This clears it at the start and at every return; the effect below then leaves the Consumer screens.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { api?.sessions?.current() }

    // Signing out or an expired session leaves the Consumer screens for the login screen, also when Android restored
    // them without a session. The splash, the login and the Partner screens need no session.
    LaunchedEffect(api, navController) {
        api?.sessions?.session?.collect { session ->
            if (session == null && navController.showsConsumer()) {
                // Its drafts can hold a label code.
                CompletedSettingsStore.clear()
                navController.leaveForLogin()
            }
        }
    }

    // Every way out of the wizard ends its run, also the system back. A wizard below the flow test is still open.
    LaunchedEffect(registrations, navController) {
        if (registrations == null) return@LaunchedEffect
        navController.currentBackStackEntryFlow.collect {
            if (!navController.hasOpenWizard()) registrations.clear()
        }
    }

    NavHost(
        navController = navController,
        startDestination = Route.Splash,
        enterTransition = {
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Start,
                animationSpec = tween(280),
            )
        },
        exitTransition = {
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.Start,
                animationSpec = tween(280),
            )
        },
        popEnterTransition = {
            slideIntoContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.End,
                animationSpec = tween(280),
            )
        },
        popExitTransition = {
            slideOutOfContainer(
                towards = AnimatedContentTransitionScope.SlideDirection.End,
                animationSpec = tween(280),
            )
        },
    ) {
        composable<Route.Splash> {
            SplashScreen(
                onSplashFinished = {
                    val signedIn = api?.sessions?.current() != null
                    navController.navigate(if (signedIn) Route.ConsumerMain else Route.Login) {
                        popUpTo<Route.Splash> { inclusive = true }
                    }
                }
            )
        }

        composable<Route.Login> {
            LoginScreen(
                audience = audience,
                onAudienceChange = onAudienceChange,
                onGoogleSignedIn = { user ->
                    api?.signIn(user)
                    onAudienceChange(AppAudience.USER)
                    navController.navigateKeepingLogin(Route.ConsumerMain)
                },
                onPartnerLoginSuccess = {
                    onAudienceChange(AppAudience.PARTNER)
                    navController.navigateKeepingLogin(Route.PartnerMain)
                },
                onPartnerSignupClick = {
                    onAudienceChange(AppAudience.PARTNER)
                    navController.navigate(Route.PartnerSignup)
                },
            )
        }

        composable<Route.PartnerSignup> {
            PartnerSignupScreen(
                onBack = { navController.popBackStack() },
            )
        }

        consumerGraph(navController, api)
        partnerGraph(navController)

        composable<Route.DeviceSettings> { entry ->
            val route = entry.toRoute<Route.DeviceSettings>()
            val audience = runCatching { AppAudience.valueOf(route.audience) }
                .getOrDefault(AppAudience.USER)
            // Only the Consumer wizard registers with the server; Partner visits have no server side yet.
            val session = if (api != null && !route.isPartnerContext) {
                navController.rememberConsumerSession(entry, api)
            } else {
                null
            }
            val target = if (session != null && api != null) session.setupTarget(route, api, registrations) else null
            val context = target?.context ?: route
            PloCareTheme(audience = audience) {
                SettingsWizardScreen(
                    context = context,
                    onBack = { navController.popBackStack() },
                    onFinished = { purifierId ->
                        if (purifierId != null) session?.selectAfterRefresh(purifierId)
                        navController.popBackStack()
                    },
                    server = target?.server,
                    purifier = target?.purifier,
                    purifierLoad = target?.load ?: DeviceLoadState.Ready,
                    onRetryPurifier = { target?.retry?.invoke() },
                    catalog = session?.catalog,
                    sensorCodes = sensorCodes.takeIf { session != null },
                    onOpenFlowTest = { deviceTitle ->
                        navController.navigate(
                            Route.FlowTest(
                                audience = route.audience,
                                settingsKey = context.settingsKey,
                                deviceTitle = deviceTitle,
                                purifierId = context.deviceId,
                            ),
                        ) {
                            launchSingleTop = true
                        }
                    },
                )
            }
        }

        composable<Route.FlowTest> { entry ->
            val route = entry.toRoute<Route.FlowTest>()
            val audience = runCatching { AppAudience.valueOf(route.audience) }
                .getOrDefault(AppAudience.USER)
            val session = if (api != null && audience == AppAudience.USER) {
                navController.rememberConsumerSession(entry, api)
            } else {
                null
            }
            val device = session?.loadedDevice(route.purifierId)
            val draft = CompletedSettingsStore.get(route.settingsKey)
            val codes = remember(session, sensorCodes) {
                if (session == null || sensorCodes == null || route.purifierId == NEW_PURIFIER_ID) {
                    null
                } else {
                    StoredSensorCodes(sensorCodes, route.purifierId) { session.readSensors(route.purifierId) }
                }
            }
            PloCareTheme(audience = audience) {
                FlowTestScreen(
                    deviceTitle = route.deviceTitle,
                    draft = draft,
                    onBack = { navController.popBackStack() },
                    sensors = device?.sensors.orEmpty(),
                    showsAmount = flowTestShowsAmount(
                        device,
                        draft,
                        // A purifier that the wizard has just registered has no ID here, only its draft.
                        awaitsDevice = session != null && (route.purifierId != NEW_PURIFIER_ID || draft == null),
                    ),
                    onCalibrate = api?.let { server ->
                        { sensorId, measured -> server.calibrate(sensorId, measured.toRequest()).kvMlMin }
                    },
                    codes = codes,
                )
            }
        }
    }
}

/** Every Consumer screen is above [Route.ConsumerMain]. */
internal fun NavHostController.showsConsumer(): Boolean =
    runCatching { getBackStackEntry<Route.ConsumerMain>() }.isSuccess

private fun NavHostController.hasOpenWizard(): Boolean =
    runCatching { getBackStackEntry<Route.DeviceSettings>() }.isSuccess

/** Back from the login screen then leaves the app. */
internal fun NavHostController.leaveForLogin() {
    navigate(Route.Login) {
        popUpTo(graph.id) { inclusive = true }
    }
}

private inline fun <reified T : Any> NavHostController.navigateKeepingLogin(destination: T) {
    navigate(destination) {
        popUpTo<Route.Login> { inclusive = false }
        launchSingleTop = true
    }
}
