package com.senplo.plocare

import android.app.Application
import android.util.Log
import com.kakao.vectormap.KakaoMapSdk
import com.senplo.plocare.di.backendModule
import com.senplo.plocare.di.initKoin
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger

class PloCareApp : Application() {
    override fun onCreate() {
        super.onCreate()

        // Initialize Koin DI
        initKoin {
            androidLogger()
            androidContext(this@PloCareApp)
            val apiBaseUrl = getString(R.string.plocare_api_base_url)
            if (apiBaseUrl.isNotBlank()) modules(backendModule(apiBaseUrl))
        }

        // Initialize Kakao Map SDK
        val kakaoAppKey = getString(R.string.kakao_app_key)
        if (kakaoAppKey.isNotBlank()) {
            // The SDK ships ARM libraries only; elsewhere (x86 emulators) the map screens show their fallback.
            try {
                KakaoMapSdk.init(this, kakaoAppKey)
            } catch (error: UnsatisfiedLinkError) {
                Log.w("PloCareApp", "Kakao map is unavailable on this device", error)
            }
        }
    }
}
