package com.senplo.plocare.network

import com.russhwolf.settings.MapSettings
import com.russhwolf.settings.Settings
import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.di.backendModule
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlinx.coroutines.test.runTest
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class RegistrationStoreTest {
    private val settings = MapSettings()
    private val store = RegistrationStore(settings)
    private val progress = RegistrationProgress(key = "key-1")

    @Test
    fun theProgressBelongsToOneRun() {
        assertNull(store.open("run-1"))
        store.save("run-1", progress)
        assertEquals(progress, RegistrationStore(settings).open("run-1"))
        assertNull(store.open("run-2"))
        store.save("run-2", RegistrationProgress(createdId = "p1"))
        assertNull(store.load("run-1"))
        store.clear()
        assertNull(store.load("run-2"))
        assertEquals(0, settings.size)
    }

    @Test
    fun aRunThatEndedWritesNothing() {
        store.open("run-1")
        store.clear()
        store.save("run-1", progress)
        assertEquals(0, settings.size)

        store.open("run-2")
        store.save("run-2", progress)
        store.save("run-1", RegistrationProgress(createdId = "p1"))
        assertEquals(progress, store.load("run-2"))
    }

    @Test
    fun anUnreadableRecordCountsAsNone() {
        store.open("run-1")
        store.save("run-1", progress)
        settings.putString(settings.keys.single(), "{")
        assertNull(store.load("run-1"))
    }

    @Test
    fun signingOutAndDeletingTheAccountForgetIt() = runTest {
        for (leave in listOf<suspend (PloCareApi) -> Unit>({ it.signOut() }, { it.deleteAccount() })) {
            val koin = startKoin {
                modules(
                    module {
                        single<Settings> { settings }
                        single { store }
                        single { HttpClientFactory.configure(HttpClient(MockEngine { respondOk() })) }
                    },
                    backendModule("http://server"),
                )
            }.koin
            try {
                val api = koin.get<PloCareApi>()
                api.sessions.save(AppSession("session-1", Long.MAX_VALUE))
                store.open("run-1")
                store.save("run-1", progress)
                assertNotNull(store.load("run-1"))
                leave(api)
                assertNull(store.load("run-1"))
            } finally {
                stopKoin()
            }
        }
    }
}
