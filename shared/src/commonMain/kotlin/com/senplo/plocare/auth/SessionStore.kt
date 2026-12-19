package com.senplo.plocare.auth

import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.time.Clock

/** The server session of the signed-in user. The server stores no name or email, so the app keeps them here. */
@Serializable
data class AppSession(
    val token: String,
    /** UTC seconds. */
    val expiresAt: Long,
    val displayName: String? = null,
    val email: String? = null,
) {
    // The token is a credential; keep it out of logs.
    override fun toString(): String = "AppSession(expiresAt=$expiresAt)"
}

/** Keeps the session across app restarts; an expired one counts as signed out. */
class SessionStore(
    private val settings: Settings,
    private val onCleared: () -> Unit = {},
    private val nowSeconds: () -> Long = { Clock.System.now().epochSeconds },
) {
    private val _session = MutableStateFlow(load())
    val session: StateFlow<AppSession?> = _session.asStateFlow()

    /** The session when it is still valid; an expired one is cleared. */
    fun current(): AppSession? {
        val session = _session.value ?: return null
        if (session.expiresAt > nowSeconds()) return session
        clear()
        return null
    }

    fun save(session: AppSession) {
        settings.putString(KEY, Json.encodeToString(AppSession.serializer(), session))
        _session.value = session
    }

    /** Changes the name shown in the app; the server does not store it. */
    fun rename(displayName: String) {
        current()?.let { save(it.copy(displayName = displayName)) }
    }

    fun clear() {
        settings.remove(KEY)
        _session.value = null
        onCleared()
    }

    private fun load(): AppSession? = settings.getStringOrNull(KEY)
        ?.let { runCatching { Json.decodeFromString(AppSession.serializer(), it) }.getOrNull() }
        ?.takeIf { it.expiresAt > nowSeconds() }

    private companion object {
        const val KEY = "plocare.session"
    }
}
