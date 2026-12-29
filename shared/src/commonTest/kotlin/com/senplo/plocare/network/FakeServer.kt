package com.senplo.plocare.network

import com.russhwolf.settings.MapSettings
import com.russhwolf.settings.Settings
import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.auth.SessionStore
import com.senplo.plocare.sensor.SensorCodeStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val NOW = 1_797_400_000L

internal class Answer(val status: Int, val body: String = "")

internal class HeldRequest {
    val arrived = CompletableDeferred<Unit>()
    val release = CompletableDeferred<Unit>()
}

/** Scripted server: answers by `METHOD /path?query` and records what it was sent. */
internal class FakeServer(
    settings: Settings = MapSettings(),
    signedIn: Boolean = true,
    sensorCodes: SensorCodeStore? = null,
) {
    val answers = mutableMapOf<String, ArrayDeque<Answer>>()
    val calls = mutableListOf<String>()
    // The screens read several routes at once.
    private val callsLock = Mutex()
    val bodies = mutableMapOf<String, String>()
    var lastAuthorization: String? = null
    var offline = false

    /** Takes a request before the scripted answers; null leaves it to them. */
    var handler: ((key: String, body: String) -> Answer?)? = null

    /** Requests that the server carries out once more, but whose answer does not arrive. */
    val lostAnswers = mutableListOf<String>()

    /** Answers wait for it. */
    var gate: Job? = null

    /** Runs before a request is answered, so a test can hold one request back. */
    var beforeAnswer: (suspend (key: String) -> Unit)? = null

    /** The phone's clock; the session of [signedIn] ends at [NOW] + 100. */
    var now = NOW
    val sessions = SessionStore(settings) { now }
    private val client = HttpClientFactory.configure(
        HttpClient(
            MockEngine { request ->
                gate?.join()
                if (offline) throw IllegalStateException("no route to host")
                val key = "${request.method.value} ${request.url.encodedPathAndQuery}"
                callsLock.withLock { calls += key }
                beforeAnswer?.invoke(key)
                lastAuthorization = request.headers[HttpHeaders.Authorization]
                bodies[key] = request.body.toByteArray().decodeToString()
                val answer = handler?.invoke(key, bodies.getValue(key)) ?: run {
                    val queue = answers[key] ?: error("unexpected $key")
                    // The last answer repeats.
                    if (queue.size > 1) queue.removeFirst() else queue.first()
                }
                if (lostAnswers.remove(key)) throw IllegalStateException("connection lost")
                respond(answer.body, HttpStatusCode.fromValue(answer.status), headersOf(HttpHeaders.ContentType, "application/json"))
            },
        ),
    )
    val api = PloCareApi(client, "http://server:3000/", sessions, sensorCodes)

    init {
        if (signedIn) sessions.save(AppSession("session-1", NOW + 100))
    }

    fun on(key: String, vararg answer: Answer) {
        answers[key] = ArrayDeque(answer.toList())
    }

    /** Holds the next request [key] back until it is released; it takes its answer only then. */
    fun holdNext(key: String): HeldRequest = HeldRequest().also { held ->
        beforeAnswer = {
            if (it == key) {
                beforeAnswer = null
                held.arrived.complete(Unit)
                held.release.await()
            }
        }
    }
}
