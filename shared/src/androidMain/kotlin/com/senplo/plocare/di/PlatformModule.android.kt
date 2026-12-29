package com.senplo.plocare.di

import android.content.Context
import com.russhwolf.settings.SharedPreferencesSettings
import com.senplo.plocare.network.RegistrationStore
import com.senplo.plocare.notification.AndroidReminderScheduler
import com.senplo.plocare.notification.ReminderScheduler
import com.senplo.plocare.sensor.KeystoreSecretStorage
import com.senplo.plocare.sensor.SensorCodeStore
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformModule: Module = module {
    // The Android application registers its Context.
    single<ReminderScheduler> { AndroidReminderScheduler(get()) }
    // `commit` waits for the disk: Android can end the app right after the request that follows a change. The file of
    // its own keeps that write small.
    single {
        val preferences = get<Context>().getSharedPreferences("plocare.registration", Context.MODE_PRIVATE)
        RegistrationStore(SharedPreferencesSettings(preferences, commit = true))
    }
    single { SensorCodeStore(KeystoreSecretStorage(get())) }
}
