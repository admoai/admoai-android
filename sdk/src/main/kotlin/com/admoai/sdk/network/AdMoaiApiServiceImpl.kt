package com.admoai.sdk.network

import com.admoai.sdk.DecisionTiming
import com.admoai.sdk.DecisionTimingStamp
import com.admoai.sdk.SDK_VERSION
import com.admoai.sdk.config.SDKConfig
import com.admoai.sdk.exception.AdMoaiException
import com.admoai.sdk.exception.AdMoaiNetworkException
import com.admoai.sdk.exception.AdMoaiValidationException
import com.admoai.sdk.interactive.CredentialRedaction
import com.admoai.sdk.interactive.LeadFormDeadlines
import com.admoai.sdk.model.request.DecisionRequest
import com.admoai.sdk.model.response.DecisionResponse
import com.admoai.sdk.monotonicNanos as defaultMonotonicNanos
import io.ktor.client.*
import io.ktor.client.call.*
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.*
import io.ktor.client.plugins.contentnegotiation.*
import io.ktor.client.plugins.logging.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Builds the API-deprecation warning message, or null when not deprecated. Pure/testable. */
internal fun deprecationWarningMessage(deprecated: String?, sunset: String?): String? {
    if (!deprecated.equals("true", ignoreCase = true)) return null
    return buildString {
        append("AdMoai API version is deprecated; upgrade the SDK / apiVersion.")
        if (!sunset.isNullOrBlank()) append(" Sunset: $sunset.")
    }
}

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
internal class AdMoaiApiServiceImpl(
    private val sdkConfig: SDKConfig,
    private val engine: HttpClientEngine?,
    private val logWarning: ((String) -> Unit)? = null,
    /** The monotonic clock Lead Generation deadlines are stamped on; null when the platform has none. */
    private val elapsedRealtime: () -> Long? = {
        try {
            android.os.SystemClock.elapsedRealtime()
        } catch (_: Throwable) {
            null
        }
    },
    /** The monotonic clock the decision request is timed on (BR-1), in nanoseconds. */
    private val monotonicNanos: () -> Long = ::defaultMonotonicNanos
) : AdMoaiApiService,
    Closeable {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true // null -> default, invalid-enum -> default (Tolerant Reader)
        prettyPrint = sdkConfig.enableLogging
    }

    /**
     * The engine this service created and therefore owns. Ktor never closes an engine passed
     * by instance (`manageEngine = false`), so without closing it explicitly in [close] every
     * `initialize()`/`configure()` with the default `networkClientEngine = null` leaked a CIO
     * selector/thread pool when the previous service was replaced.
     */
    private val ownedEngine: HttpClientEngine? = if (engine == null) CIO.create() else null

    private val httpClient: HttpClient = HttpClient(engine ?: ownedEngine!!) {
        // A tracking beacon is terminal: the engine records the event on the first response.
        // `/v1/tracking` answers a click with `302 Location: <destination>` so a browser can
        // record-and-land in one hop, but an SDK beacon is not navigation. Following it sent a
        // second, invisible GET to the advertiser's landing page on every click, carrying this
        // client's `Accept: application/json`; a destination that rejects non-HTML requests then
        // failed the beacon. The decision POST is unaffected — Ktor never follows a POST redirect.
        followRedirects = false
        install(ContentNegotiation) {
            json(json)
        }
        if (sdkConfig.enableLogging) {
            install(Logging) {
                logger = object : Logger {
                    override fun log(message: String) {
                        println("[Ktor]: ${CredentialRedaction.redact(message)}")
                    }
                }
                level = LogLevel.ALL
            }
        }
        install(HttpTimeout) {
            requestTimeoutMillis = sdkConfig.networkRequestTimeoutMs
            connectTimeoutMillis = sdkConfig.networkConnectTimeoutMs
            socketTimeoutMillis = sdkConfig.networkSocketTimeoutMs
        }
        defaultRequest {
            url(sdkConfig.baseUrl)
        }
    }

    override fun requestAds(request: DecisionRequest): Flow<DecisionResponse> = flow {
        try {
            // Encoded here, with the same `json`, so the work of building the body stays outside the
            // timed window below. ContentNegotiation passes a String body through untouched, so the
            // bytes on the wire and the Content-Type are the ones `setBody(request)` produced.
            val bodyText = json.encodeToString(DecisionRequest.serializer(), request)
            // The network time of this answer (BR-1): from handing the built request to the transport
            // until `post` returns, which Ktor does only once the whole body is in memory, before
            // anything reads or decodes it. Kept only when the body decodes below (BR-2).
            val startNs = monotonicNanos()
            val httpResponse = httpClient.post("v1/decision") {
                contentType(ContentType.Application.Json)
                accept(ContentType.Application.Json)
                header(HttpHeaders.UserAgent, "AdMoaiSDK/$SDK_VERSION")
                sdkConfig.defaultLanguage?.let { lang ->
                    header(HttpHeaders.AcceptLanguage, lang)
                }
                sdkConfig.apiVersion?.let { version ->
                    header("X-Decision-Version", version)
                }
                setBody(bodyText)
            }
            val endNs = monotonicNanos()
            warnIfDeprecated(httpResponse)

            // Gate on status BEFORE decoding. Ktor's `expectSuccess` defaults to false and no
            // HttpResponseValidator is installed, so without this the engine's JSON error envelope
            // — which is shape-identical to a success envelope — deserializes cleanly into
            // DecisionResponse(success=false, data=null, errors=[...]) and is emitted as a normal
            // Flow item. A publisher checking `data.isEmpty()` then reads a rejected request as
            // no-fill. iOS and Flutter both branch on status and raise; this makes the three agree.
            if (!httpResponse.status.isSuccess()) {
                throw errorForStatus(httpResponse)
            }

            val response: DecisionResponse = httpResponse.body()
            LeadFormDeadlines.stamp(response, httpResponse.headers[HttpHeaders.Date], elapsedRealtime = elapsedRealtime)
            DecisionTimingStamp.stamp(response, DecisionTiming.measured(startNs, endNs))

            emit(response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AdMoaiException) {
            // Already a typed SDK failure (e.g. the validation error raised just above) — rethrow
            // rather than re-wrapping it as a generic network error and losing `errors[]`.
            throw e
        } catch (e: Exception) {
            throw AdMoaiNetworkException(
                message = "Network request failed: ${e.message}",
                cause = e
            )
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Maps a non-2xx decision response to a typed SDK exception.
     *
     * 422 is the engine's validation rejection: its `errors[]` tells the publisher which placement
     * key, custom-targeting key or journeyOpt value was refused, and it raises
     * [AdMoaiValidationException]. Every other status surfaces as [AdMoaiNetworkException] carrying
     * the status code, matching the pre-existing contract asserted by Ktor3IntegrationTest; on a
     * 4xx it also carries the envelope's `errors[]` (a 400 `10009` is how a workspace without
     * Audience Signals refuses a device carrier or category), and the codes join the message.
     *
     * A body that is absent or unparseable leaves `errors` empty: the status alone is enough to
     * know the request was rejected, and degrading a 422 to "network error" would lose that.
     */
    private suspend fun errorForStatus(response: HttpResponse): AdMoaiException {
        val status = response.status
        val errors = if (status.value in 400..499) {
            runCatching { response.body<DecisionResponse>().errors }.getOrNull().orEmpty()
        } else {
            emptyList()
        }
        if (status == HttpStatusCode.UnprocessableEntity) {
            return AdMoaiValidationException(errors)
        }
        val kind = if (status.value in 500..599) "Server" else "Client"
        val codes = if (errors.isEmpty()) "" else ": " + errors.joinToString("; ") { "${it.code} ${it.message}" }
        return AdMoaiNetworkException(
            message = "$kind error: ${status.value} ${status.description}$codes",
            statusCode = status.value,
            errors = errors
        )
    }

    override fun fireTrackingUrl(url: String): Flow<Unit> = flow {
        try {
            val response: HttpResponse = httpClient.get(url) {
                header(HttpHeaders.UserAgent, "AdMoaiSDK/$SDK_VERSION")
                sdkConfig.defaultLanguage?.let { lang ->
                    header(HttpHeaders.AcceptLanguage, lang)
                }
                // Tracking version-routes on X-Tracking-Version, NOT X-Decision-Version; the wrong
                // header silently falls back to the legacy handler and breaks CPT completion.
                sdkConfig.apiVersion?.let { version ->
                    header("X-Tracking-Version", version)
                }
            }
            // A 3xx is the engine's answer, not a hop to take: a click is recorded before the
            // `302` is written, so the redirect is as much an acceptance as a `2xx`.
            if (!response.status.isSuccess() && response.status.value !in 300..399) {
                throw AdMoaiNetworkException(
                    "Tracking request failed with status ${response.status}",
                    statusCode = response.status.value
                )
            }
            emit(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: AdMoaiNetworkException) {
            // Already typed, with the status a caller decides a retry on.
            throw e
        } catch (e: Exception) {
            throw AdMoaiNetworkException("Tracking request failed: ${e.message}", e)
        }
    }.flowOn(Dispatchers.IO)

    override fun getHttpRequestData(request: DecisionRequest): AdmoaiHttpRequest {
        val url = sdkConfig.baseUrl.trimEnd('/') + "/v1/decision"
        val headers = mutableMapOf<String, String>()
        headers["Content-Type"] = ContentType.Application.Json.toString()
        headers["Accept"] = ContentType.Application.Json.toString()
        headers[HttpHeaders.UserAgent] = "AdMoaiSDK/$SDK_VERSION"
        sdkConfig.defaultLanguage?.let { lang ->
            headers[HttpHeaders.AcceptLanguage] = lang
        }
        sdkConfig.apiVersion?.let { version ->
            headers["X-Decision-Version"] = version
        }
        val body = json.encodeToString(request)

        return AdmoaiHttpRequest(
            url = url,
            method = "POST",
            headers = headers,
            body = body
        )
    }

    private fun warnIfDeprecated(response: HttpResponse) {
        val message = deprecationWarningMessage(
            deprecated = response.headers["X-API-Deprecated"],
            sunset = response.headers["Sunset"] ?: response.headers["X-API-Sunset"]
        ) ?: return
        logWarning?.invoke(message)
    }

    override fun close() {
        httpClient.close()
        ownedEngine?.close()
    }
}
