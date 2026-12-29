package com.senplo.plocare.di

import com.russhwolf.settings.Settings
import com.senplo.plocare.auth.SessionStore
import com.senplo.plocare.network.PloCareApi
import com.senplo.plocare.network.RegistrationStore
import com.senplo.plocare.network.createPlatformHttpClient
import com.senplo.plocare.notification.ReminderScheduler
import com.senplo.plocare.notification.ReplacementReminders
import com.senplo.plocare.sensor.SensorCodeStore
import io.ktor.client.HttpClient
import org.koin.core.context.startKoin
import org.koin.core.module.Module
import org.koin.dsl.KoinAppDeclaration
import org.koin.dsl.module
import org.koin.mp.KoinPlatform

expect val platformModule: Module

val networkModule = module {
    single<HttpClient> { createPlatformHttpClient() }
}

val storageModule = module {
    single<Settings> { Settings() }
}

/** Null on platforms without a [ReminderScheduler]. */
internal fun replacementReminders(): ReplacementReminders? =
    KoinPlatform.getKoinOrNull()?.let { koin -> koin.getOrNull<ReminderScheduler>()?.let { koin.get<ReplacementReminders>() } }

/** Null on platforms that bind no store (all but Android); the wizard then has only the saved state of its screen. */
internal fun registrationStore(): RegistrationStore? = KoinPlatform.getKoinOrNull()?.getOrNull()

/** Null on platforms without a safe place for the label codes (Web and JVM); the user then scans the label. */
internal fun sensorCodeStore(): SensorCodeStore? = KoinPlatform.getKoinOrNull()?.getOrNull()

/** Connects the app to `plocare-backend` at [baseUrl]; without this module the app shows sample data. */
fun backendModule(baseUrl: String): Module = module {
    single {
        // Signing out, deleting the account, and an expired session all end here.
        val sessions = SessionStore(
            get(),
            onCleared = {
                replacementReminders()?.clear()
                registrationStore()?.clear()
            },
        )
        PloCareApi(get(), baseUrl, sessions, getOrNull())
    }
}

private val notificationModule = module {
    single { ReplacementReminders(get(), get()) }
}

val appModule = module {
    includes(networkModule, storageModule, notificationModule, platformModule)
}

fun initKoin(appDeclaration: KoinAppDeclaration = {}) =
    startKoin {
        appDeclaration()
        modules(appModule)
    }
