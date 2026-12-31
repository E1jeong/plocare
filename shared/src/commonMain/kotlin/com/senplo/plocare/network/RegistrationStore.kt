package com.senplo.plocare.network

import com.russhwolf.settings.Settings
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Keeps the [RegistrationProgress] of the open settings wizard on the phone. The state that Android saves with the
 * screen ends when the app goes to the background, but a registration goes on there (WIZ-06). It holds one wizard run;
 * `PloCareNavHost` clears it when no wizard is open, and the end of the session does too. That ends the run: its screen
 * still works during the exit animation, but nothing it does there is kept.
 *
 * The daily check can end the session on another thread, so every access to [openRun] and the record holds [lock].
 */
class RegistrationStore(private val settings: Settings) {
    /** [run] ties the progress to one wizard, so the one for another purifier never takes over its key. */
    @Serializable
    private class Record(val run: String, val key: String?, val createdId: String?, val obsoleteId: String?)

    private val lock = SynchronizedObject()

    /** The run that may write. A wizard opens it at every start, also after a rotation, a restore or the flow test. */
    internal var openRun: String? = null
        get() = synchronized(lock) { field }
        private set

    /** Lets [run] write, and returns what is kept for it. */
    fun open(run: String): RegistrationProgress? = synchronized(lock) {
        openRun = run
        load(run)
    }

    /** Null when nothing is kept for this [run]. */
    internal fun load(run: String): RegistrationProgress? = synchronized(lock) { settings.getStringOrNull(KEY) }
        ?.let { runCatching { Json.decodeFromString(Record.serializer(), it) }.getOrNull() }
        ?.takeIf { it.run == run }
        ?.let { RegistrationProgress(it.key, it.createdId, it.obsoleteId) }

    /** Does nothing for a [run] that is not open. */
    fun save(run: String, progress: RegistrationProgress) {
        val record = Record(run, progress.key, progress.createdId, progress.obsoleteId)
        synchronized(lock) {
            if (run == openRun) settings.putString(KEY, Json.encodeToString(Record.serializer(), record))
        }
    }

    /** Ends the open run and forgets its progress. */
    fun clear() {
        synchronized(lock) {
            openRun = null
            if (settings.hasKey(KEY)) settings.remove(KEY)
        }
    }

    private companion object {
        const val KEY = "plocare.registration"
    }
}
