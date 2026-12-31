package com.senplo.plocare.network

import com.russhwolf.settings.MapSettings
import com.russhwolf.settings.Settings
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** WIZ-07: the daily check ends an expired session on its own thread while the wizard works on the main thread. */
class RegistrationStoreThreadsTest {
    private val progress = RegistrationProgress(createdId = "p1")

    /** Runs [duringWrite] or [duringRemove] once on another thread, right before the change reaches the phone. */
    private class InterruptedSettings(val stored: MapSettings = MapSettings()) : Settings by stored {
        var duringWrite: (() -> Unit)? = null
        var duringRemove: (() -> Unit)? = null
        private var other: Thread? = null

        override fun putString(key: String, value: String) {
            interrupt(duringWrite.also { duringWrite = null })
            stored.putString(key, value)
        }

        override fun remove(key: String) {
            interrupt(duringRemove.also { duringRemove = null })
            stored.remove(key)
        }

        /** Goes on after a while when the other thread has to wait for this one. */
        private fun interrupt(action: (() -> Unit)?) {
            if (action != null) other = thread(isDaemon = true) { action() }.apply { join(500) }
        }

        fun awaitOther() = other!!.run {
            join(10_000)
            assertEquals(Thread.State.TERMINATED, state)
        }
    }

    private val settings = InterruptedSettings()
    private val store = RegistrationStore(settings)

    @Test
    fun aSessionThatEndsDuringASaveLeavesNothing() {
        store.open("run-1")
        settings.duringWrite = store::clear
        store.save("run-1", progress)
        settings.awaitOther()
        assertNull(store.openRun)
        assertEquals(0, settings.stored.size)
    }

    @Test
    fun aRunThatOpensDuringAClearKeepsItsProgress() {
        store.open("run-1")
        store.save("run-1", RegistrationProgress(key = "key-1"))
        settings.duringRemove = {
            store.open("run-2")
            store.save("run-2", progress)
        }
        store.clear()
        settings.awaitOther()
        assertEquals("run-2", store.openRun)
        assertEquals(progress, RegistrationStore(settings.stored).load("run-2"))
    }
}
