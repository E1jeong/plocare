package com.senplo.plocare.di

import com.senplo.plocare.notification.AndroidReminderScheduler
import com.senplo.plocare.notification.ReminderScheduler
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformModule: Module = module {
    // The Android application registers its Context.
    single<ReminderScheduler> { AndroidReminderScheduler(get()) }
}
