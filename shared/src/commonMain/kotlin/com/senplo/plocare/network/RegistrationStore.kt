package com.senplo.plocare.network

import com.russhwolf.settings.Settings
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Keeps the [RegistrationProgress] of the open settings wizard on the phone. The state that Android saves with the
 * screen ends when the app goes to the background, but a registration goes on there (WIZ-06). It holds one wizard run;
 * `PloCareNavHost` clears it when no wizard is open, and the end of the session does too.
 */
class RegistrationStore(private val settings: Settings) {
    /** [run] ties the progress to one wizard, so the one for another purifier never takes over its key. */
    @Serializable
    private class Record(val run: String, val key: String?, val createdId: String?, val obsoleteId: String?)

    /** Null when nothing is kept for this [run]. */
    fun load(run: String): RegistrationProgress? = settings.getStringOrNull(KEY)
        ?.let { runCatching { Json.decodeFromString(Record.serializer(), it) }.getOrNull() }
        ?.takeIf { it.run == run }
        ?.let { RegistrationProgress(it.key, it.createdId, it.obsoleteId) }

    fun save(run: String, progress: RegistrationProgress) {
        val record = Record(run, progress.key, progress.createdId, progress.obsoleteId)
        settings.putString(KEY, Json.encodeToString(Record.serializer(), record))
    }

    fun clear() {
        if (settings.hasKey(KEY)) settings.remove(KEY)
    }

    private companion object {
        const val KEY = "plocare.registration"
    }
}
