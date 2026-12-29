package com.senplo.plocare.di

import com.senplo.plocare.sensor.KeychainSecretStorage
import com.senplo.plocare.sensor.SensorCodeStore
import org.koin.core.module.Module
import org.koin.dsl.module

actual val platformModule: Module = module {
    single { SensorCodeStore(KeychainSecretStorage()) }
}
