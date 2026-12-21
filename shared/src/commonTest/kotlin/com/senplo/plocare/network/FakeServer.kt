package com.senplo.plocare.network

import com.russhwolf.settings.MapSettings
import com.russhwolf.settings.Settings
import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.auth.SessionStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.Job

internal const val NOW = 1_797_400_000L

internal class Answer(val status: Int, val body: String = "")

/** Scripted server: answers by `METHOD /path` and records what it was sent. */
internal class FakeServer(settings: Settings = MapSettings(), signedIn: Boolean = true) {
    val answers = mutableMapOf<String, ArrayDeque<Answer>>()
    val calls = mutableListOf<String>()
    val bodies = mutableMapOf<String, String>()
    var lastAuthorization: String? = null
    var offline = false

    /** Answers wait for it. */
    var gate: Job? = null
    val sessions = SessionStore(settings) { NOW }
    private val client = HttpClientFactory.configure(
        HttpClient(
            MockEngine { request ->
                gate?.join()
                if (offline) throw IllegalStateException("no route to host")
                val key = "${request.method.value} ${request.url.encodedPath}"
                calls += key
                lastAuthorization = request.headers[HttpHeaders.Authorization]
                bodies[key] = request.body.toByteArray().decodeToString()
                val queue = answers[key] ?: error("unexpected $key")
                // The last answer repeats.
                val answer = if (queue.size > 1) queue.removeFirst() else queue.first()
                respond(answer.body, HttpStatusCode.fromValue(answer.status), headersOf(HttpHeaders.ContentType, "application/json"))
            },
        ),
    )
    val api = PloCareApi(client, "http://server:3000/", sessions)

    init {
        if (signedIn) sessions.save(AppSession("session-1", NOW + 100))
    }

    fun on(key: String, vararg answer: Answer) {
        answers[key] = ArrayDeque(answer.toList())
    }
}
