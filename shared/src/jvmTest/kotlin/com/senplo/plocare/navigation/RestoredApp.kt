package com.senplo.plocare.navigation

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.russhwolf.settings.MapSettings
import com.senplo.plocare.network.Answer
import com.senplo.plocare.network.FakeServer
import com.senplo.plocare.network.PloCareApi
import com.senplo.plocare.network.RegistrationStore
import com.senplo.plocare.ui.theme.PloCareTheme

/** The app's navigation host. [restore] starts it again from its saved state, as Android does after it ended the app. */
@OptIn(ExperimentalTestApi::class)
internal class RestoredApp(private val test: ComposeUiTest) {
    private class Start(val api: PloCareApi?, val registry: SaveableStateRegistry) : ViewModelStoreOwner, LifecycleOwner {
        override val viewModelStore = ViewModelStore()
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    private var start by mutableStateOf<Start?>(null)
    lateinit var nav: NavHostController
        private set

    /** On the phone, so it outlives the app. */
    val stored = MapSettings()

    /** Of the running app: every start makes a new one, so a wizard that does not open its run again keeps nothing. */
    var registrations = RegistrationStore(stored)
        private set

    /** Destinations since the last start, the first one included. */
    val visited = mutableListOf<NavDestination>()

    init {
        test.setContent {
            start?.let { current ->
                CompositionLocalProvider(
                    LocalSaveableStateRegistry provides current.registry,
                    LocalViewModelStoreOwner provides current,
                    LocalLifecycleOwner provides current,
                ) {
                    PloCareTheme {
                        nav = rememberNavController()
                        // Before the host, so a navigation right after the start is recorded too.
                        remember(nav) { nav.addOnDestinationChangedListener { _, destination, _ -> visited += destination } }
                        PloCareNavHost(navController = nav, api = current.api, registrations = registrations)
                    }
                }
            }
        }
    }

    fun launch(api: PloCareApi?) = show(api, emptyMap())

    /** Saves the state, ends the app, and starts it with [api]. */
    fun restore(api: PloCareApi?) {
        val saved = test.runOnIdle { start!!.registry.performSave() }
        // The view models are not cleared: Android ends the process without that, and it would empty the saved state.
        test.runOnIdle { start = null }
        test.waitForIdle()
        show(api, saved)
    }

    /** Leaves the app and comes back to it; Android keeps the activity. [meanwhile] runs in the background. */
    fun background(meanwhile: () -> Unit) {
        test.runOnIdle { start!!.lifecycle.currentState = Lifecycle.State.CREATED }
        test.waitForIdle()
        meanwhile()
        test.runOnIdle { start!!.lifecycle.currentState = Lifecycle.State.RESUMED }
        test.waitForIdle()
    }

    private fun show(api: PloCareApi?, saved: Map<String, List<Any?>>) {
        test.runOnIdle {
            visited.clear()
            registrations = RegistrationStore(stored)
            start = Start(api, SaveableStateRegistry(saved) { true })
        }
        test.waitForIdle()
    }

    fun open(vararg routes: Route) = routes.forEach { route ->
        test.runOnIdle { nav.navigate(route) }
        test.waitForIdle()
    }

    fun back() {
        test.runOnIdle { nav.popBackStack() }
        pass()
    }

    /** Leaves the start screen for [route], which stays above the login as after a sign-in. */
    fun openFromLogin(vararg routes: Route) {
        test.runOnIdle { nav.navigate(Route.Login) { popUpTo<Route.Splash> { inclusive = true } } }
        test.waitForIdle()
        open(*routes)
    }

    inline fun <reified T : Route> isAt(): Boolean = nav.currentDestination?.hasRoute<T>() == true

    inline fun <reified T : Route> visits(): Int = visited.count { it.hasRoute<T>() }

    /** Lets time for the animation, the server and the automatic retry pass. */
    fun pass(millis: Long = 1_000) {
        test.mainClock.advanceTimeBy(millis)
        test.waitForIdle()
    }

    fun shows(text: String): Boolean =
        test.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()

    fun waitFor(text: String) = test.waitUntil("shows $text", 5_000) { shows(text) }

    fun node(text: String): SemanticsNodeInteraction = test.onAllNodes(hasText(text, substring = true)).onFirst()
}

@OptIn(ExperimentalTestApi::class)
internal fun withApp(block: ComposeUiTest.(RestoredApp) -> Unit) = runComposeUiTest { block(RestoredApp(this)) }

/** A server with the purifiers [ids], each with one filter `필터 <id>`. */
internal fun consumerServer(vararg ids: String, signedIn: Boolean = true) = FakeServer(signedIn = signedIn).apply {
    list(*ids)
    for (id in listOf("p1", "p2")) {
        on("GET /v1/purifiers/$id/usage", Answer(200, """{"total_ml":0,"today_ml":0,"daily_avg_ml":0,"recent_daily":[],"last_seen_at":null}"""))
        on("GET /v1/purifiers/$id/replacements", Answer(200, "[]"))
    }
    on("GET /v1/catalog/models", Answer(200, "[]"))
    on("GET /v1/account/contact", Answer(200, CONTACT))
    on("GET /v1/visit-requests", Answer(200, "[]"))
    on("GET /v1/inquiries", Answer(200, "[]"))
}

internal fun FakeServer.list(vararg ids: String) = on("GET /v1/purifiers", Answer(200, ids.joinToString(",", "[", "]", transform = ::purifier)))

private fun purifier(id: String) = """{"id":"$id","nickname":"정수기 $id","model_code":"A-1","catalog_model_id":null,
 "filtration_type":"direct","management_type":"self","prv_pressure_ckgf_cm2":null,"household_size":null,"address":null,
 "installed_on":"2026-12-01","filters":[{"id":"f-$id","stage":1,"name":"필터 $id","filter_type":"sediment","cycle_months":6,
 "rated_capacity_ml":null,"baseline_ml":0,"installed_on":"2026-12-01"}],"devices":[],"created_at":1797300000}"""

private const val CONTACT = """{"name":"홍길동","phone":"01000000000","road_address":"시험로 1","address_detail":"101호",
 "postcode":"00000","note":null,"consent":null}"""
