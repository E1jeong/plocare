package com.senplo.plocare.network

import com.senplo.plocare.auth.AppSession
import com.senplo.plocare.auth.GoogleUser
import com.senplo.plocare.auth.SessionStore
import com.senplo.plocare.sensor.SensorCodeStore
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException

sealed class ApiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** No answer from the server: no network, a wrong address, or a timeout. */
    class Offline(cause: Throwable) : ApiException("Server unreachable", cause)

    /** The session (or, on login, the Google token) is not accepted. */
    class Unauthorized : ApiException("Not authorized")

    /** [reason] tells the conflicts of one route apart, e.g. `consent_required`. */
    class Status(val code: Int, val reason: String? = null) : ApiException("Server answered $code ${reason.orEmpty()}".trim())

    class Unexpected(cause: Throwable) : ApiException("Unreadable server answer", cause)
}

/** Reason of the `409` to a conditional deletion. */
internal const val PURIFIER_HAS_SENSOR = "purifier_has_sensor"

/**
 * App routes of `plocare-backend`; the contract is its `openapi.json`. A `401` on a signed-in call clears the
 * session, which sends the app back to the login screen.
 */
class PloCareApi(
    private val client: HttpClient,
    baseUrl: String,
    val sessions: SessionStore,
    /**
     * Goes with the user's own sign-out, account, and purifiers. An expired or refused session keeps it, because the user
     * comes back to the same sensors.
     */
    private val sensorCodes: SensorCodeStore? = null,
) {
    private val baseUrl = baseUrl.trimEnd('/')

    /** Exchanges the Google ID token for a server session and keeps it. */
    suspend fun signIn(user: GoogleUser) {
        val response = send(HttpMethod.Post, "/v1/auth/google", GoogleLoginRequest(user.idToken), token = null)
        val login = response.read<LoginResponse>()
        sessions.save(AppSession(login.sessionToken, login.expiresAt, user.displayName, user.email))
    }

    /** Signs out on this phone in every case; without a connection the server session ends at its expiry. */
    suspend fun signOut() {
        val token = sessions.current()?.token
        try {
            if (token != null) send(HttpMethod.Post, "/v1/auth/logout", token = token)
        } catch (_: ApiException) {
            // The local sign-out below does not depend on the server.
        } finally {
            sessions.clear()
            sensorCodes?.clear()
        }
    }

    /** Deletes the account with everything in it and signs out on this phone. */
    suspend fun deleteAccount() {
        authorized(HttpMethod.Delete, "/v1/auth/account")
        sessions.clear()
        sensorCodes?.clear()
    }

    suspend fun catalogModels(): List<CatalogModelResponse> = authorized(HttpMethod.Get, "/v1/catalog/models").read()

    suspend fun purifiers(): List<PurifierResponse> = authorized(HttpMethod.Get, "/v1/purifiers").read()

    suspend fun createPurifier(request: CreatePurifierRequest): PurifierResponse =
        authorized(HttpMethod.Post, "/v1/purifiers", request).read()

    suspend fun updatePurifier(id: String, request: UpdatePurifierRequest): PurifierResponse =
        authorized(HttpMethod.Patch, "/v1/purifiers/$id", request).read()

    /** With [ifNoSensor] a purifier with a sensor stays, and the server answers `409` with [PURIFIER_HAS_SENSOR]. */
    suspend fun deletePurifier(id: String, ifNoSensor: Boolean = false) {
        try {
            authorized(HttpMethod.Delete, "/v1/purifiers/$id" + if (ifNoSensor) "?if_no_sensor=true" else "")
        } catch (e: ApiException.Status) {
            // The answer to an earlier deletion can be lost.
            if (e.code == HttpStatusCode.NotFound.value) sensorCodes?.deletePurifier(id)
            throw e
        }
        sensorCodes?.deletePurifier(id)
    }

    suspend fun usage(purifierId: String): PurifierUsageResponse =
        authorized(HttpMethod.Get, "/v1/purifiers/$purifierId/usage").read()

    suspend fun replacements(purifierId: String): List<ReplacementResponse> =
        authorized(HttpMethod.Get, "/v1/purifiers/$purifierId/replacements").read()

    suspend fun replaceFilters(purifierId: String, request: CreateReplacementRequest): PurifierResponse =
        authorized(HttpMethod.Post, "/v1/purifiers/$purifierId/replacements", request).read()

    /** Submits a sensor's `CAL_END` measurement; the server computes the flow rate from it. */
    suspend fun calibrate(sensorId: String, request: CalibrationRequest): CalibrationResponse =
        authorized(HttpMethod.Post, "/v1/devices/$sensorId/calibrations", request).read()

    suspend fun undoReplacement(purifierId: String, replacementId: String) {
        authorized(HttpMethod.Delete, "/v1/purifiers/$purifierId/replacements/$replacementId")
    }

    suspend fun contact(): ContactResponse = authorized(HttpMethod.Get, "/v1/account/contact").read()

    suspend fun updateContact(request: UpdateContactRequest): ContactResponse =
        authorized(HttpMethod.Patch, "/v1/account/contact", request).read()

    suspend fun deleteContact() {
        authorized(HttpMethod.Delete, "/v1/account/contact")
    }

    /** Newest first. */
    suspend fun inquiries(): List<InquiryResponse> = authorized(HttpMethod.Get, "/v1/inquiries").read()

    suspend fun createInquiry(request: CreateInquiryRequest): InquiryResponse =
        authorized(HttpMethod.Post, "/v1/inquiries", request).read()

    /** Every status, newest first. */
    suspend fun visits(): List<VisitResponse> = authorized(HttpMethod.Get, "/v1/visit-requests").read()

    suspend fun createVisit(request: CreateVisitRequest): VisitResponse =
        authorized(HttpMethod.Post, "/v1/visit-requests", request).read()

    suspend fun cancelVisit(id: String): VisitResponse =
        authorized(HttpMethod.Post, "/v1/visit-requests/$id/cancel").read()

    suspend fun createClaim(purifierId: String): CreateClaimResponse =
        authorized(HttpMethod.Post, "/v1/devices/claims", CreateClaimRequest(purifierId)).read()

    suspend fun claimStatus(claimId: String): ClaimStatus =
        authorized(HttpMethod.Get, "/v1/devices/claims/$claimId").read<ClaimStatusResponse>().status

    private suspend fun authorized(method: HttpMethod, path: String, body: Any? = null): HttpResponse {
        val token = sessions.current()?.token ?: throw ApiException.Unauthorized()
        return try {
            send(method, path, body, token)
        } catch (e: ApiException.Unauthorized) {
            // A late answer to an old token must not end a newer session.
            if (sessions.session.value?.token == token) sessions.clear()
            throw e
        }
    }

    private suspend fun send(method: HttpMethod, path: String, body: Any? = null, token: String?): HttpResponse {
        val response = try {
            client.request(baseUrl + path) {
                this.method = method
                if (token != null) bearerAuth(token)
                if (body != null) {
                    contentType(ContentType.Application.Json)
                    setBody(body)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw ApiException.Offline(e)
        }
        return when {
            response.status.isSuccess() -> response
            response.status == HttpStatusCode.Unauthorized -> throw ApiException.Unauthorized()
            response.status == HttpStatusCode.Conflict -> {
                val conflict = try {
                    response.read<ConflictResponse>()
                } catch (_: ApiException.Unexpected) {
                    null
                }
                throw ApiException.Status(response.status.value, conflict?.code)
            }
            else -> throw ApiException.Status(response.status.value)
        }
    }

    private suspend inline fun <reified T> HttpResponse.read(): T = try {
        body()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw ApiException.Unexpected(e)
    }
}

/** Korean message for a failed server call. */
fun Throwable.serverFailureMessage(): String = when (this) {
    is ApiException.Offline -> "서버에 연결하지 못했어요. 인터넷 연결을 확인한 뒤 다시 시도해 주세요."
    is ApiException.Unauthorized -> "로그인이 만료됐어요. 다시 로그인해 주세요."
    else -> "서버에서 처리하지 못했어요. 잠시 후 다시 시도해 주세요."
}
