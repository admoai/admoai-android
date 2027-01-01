package com.admoai.sdk.e2e

import com.admoai.sdk.Admoai
import com.admoai.sdk.LatencyResponse
import com.admoai.sdk.SlideStep
import com.admoai.sdk.checkClickKeys
import com.admoai.sdk.checkContentKeys
import com.admoai.sdk.checkDispatchedBeacons
import com.admoai.sdk.checkDispatchedExactAppend
import com.admoai.sdk.checkEngineAcceptedEveryBeacon
import com.admoai.sdk.checkJourneyStageKey
import com.admoai.sdk.checkLatencyPair
import com.admoai.sdk.checkMetadata
import com.admoai.sdk.checkSlideChangeStepBeacons
import com.admoai.sdk.checkSlides
import com.admoai.sdk.checkStyleIn
import com.admoai.sdk.checkTemplateKey
import com.admoai.sdk.config.DeviceConfig
import com.admoai.sdk.config.SDKConfig
import com.admoai.sdk.describeBeacon
import com.admoai.sdk.exception.AdMoaiConfigurationException
import com.admoai.sdk.exception.AdMoaiValidationException
import com.admoai.sdk.expectationFailure
import com.admoai.sdk.interactive.FormExperienceType
import com.admoai.sdk.interactive.LeadFormValueProvider
import com.admoai.sdk.interactive.LeadFormValues
import com.admoai.sdk.interactive.SecureFormSurface
import com.admoai.sdk.interactive.StandardAttributeKey
import com.admoai.sdk.isServedPlusPair
import com.admoai.sdk.model.common.JourneyOpt
import com.admoai.sdk.model.request.DecisionRequestBuilder
import com.admoai.sdk.model.request.DeviceCategory
import com.admoai.sdk.model.request.DistanceBounds
import com.admoai.sdk.model.request.PlacementFormat
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.InteractiveExperience
import com.admoai.sdk.model.response.MatchedPoint
import com.admoai.sdk.model.response.Slide
import com.admoai.sdk.model.response.getContent
import com.admoai.sdk.model.response.hasContents
import com.admoai.sdk.model.response.matchedPoints
import com.admoai.sdk.model.response.slides
import com.admoai.sdk.parseSlideStep
import com.admoai.sdk.requireBooleanExpectations
import com.admoai.sdk.utils.getSkipOffset
import com.admoai.sdk.utils.getVastTagUrl
import com.admoai.sdk.utils.getVastXmlBase64
import com.admoai.sdk.utils.isJourneyAd
import com.admoai.sdk.utils.isJourneyCompletion
import com.admoai.sdk.utils.isSkippable
import com.admoai.sdk.utils.isVastTagDelivery
import com.admoai.sdk.utils.isVastXmlDelivery
import com.admoai.sdk.utils.journeyInstanceId
import com.admoai.sdk.withoutTimingValues
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.cio.CIO
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.readRawBytes
import io.ktor.http.HttpHeaders
import io.ktor.http.content.ByteArrayContent
import io.ktor.http.contentType
import io.ktor.http.headersOf
import java.util.Collections
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Shared cross-SDK manifest interpreter.
 *
 * Executes `e2e-scenarios.json`, the cross-SDK scenario manifest. The manifest is the single
 * definition of each declarative scenario; this file is only the Kotlin interpreter for it.
 *
 * Why a manifest: the 37 hand-written journey scenarios exist three times, once per language, and
 * they had ALREADY drifted — this suite's K1 asserted less than iOS's and Flutter's, which is why a
 * pinned-ULID bug failed on only two of the three. Every hand-written scenario is three more
 * chances to diverge. Here a scenario is added once, as data, and all three SDKs execute the same
 * claims.
 *
 * Scope: declarative scenarios only. Anything procedural (log capture, concurrency, retry, TTL
 * sleeps) stays hand-written, because that genuinely differs per platform.
 */
private val manifestJson = Json { ignoreUnknownKeys = true }

private fun loadManifest(): JsonObject {
    val stream = object {}.javaClass.classLoader
        ?.getResourceAsStream("e2e-scenarios.json")
        ?: error("e2e-scenarios.json is not on the test resource path")
    return manifestJson.parseToJsonElement(stream.bufferedReader().readText()).jsonObject
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.content?.toIntOrNull()

private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

private fun JsonObject.dbl(key: String): Double? = (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()

/**
 * The manifest `schemaVersion`s this runner executes. Version 7 only adds `request.interactiveExperience`,
 * version 8 only adds `expect.creative.interactiveExperience`, version 10 only adds
 * `request.interactiveExperience.supportedTypes`, version 11 only adds the `preference_collector`
 * descriptor type, version 12 only adds the `slideChange` step of `slideTracking` and version 13 only adds
 * the declared type `save_to_wallet` and version 14 only adds `request.acceptLanguage` and
 * `expect.creative.metadata.language` (all executed below); every version-6 scenario is unchanged, so a
 * runner that executes 14 executes every earlier one.
 */
internal val SUPPORTED_SCHEMA_VERSIONS = setOf(6, 7, 8, 9, 10, 11, 12, 13, 14)

/** Refuses a manifest `schemaVersion` this runner does not execute. */
internal fun checkSchemaVersion(schemaVersion: Int?) {
    check(schemaVersion in SUPPORTED_SCHEMA_VERSIONS) {
        "e2e-scenarios.json is schemaVersion $schemaVersion; this runner knows schemaVersions " +
            "${SUPPORTED_SCHEMA_VERSIONS.sorted()} (7 only adds request.interactiveExperience, 8 only adds " +
            "expect.creative.interactiveExperience, 9 only adds latencyPair and 10 only adds " +
            "request.interactiveExperience.supportedTypes, 11 only adds the preference_collector descriptor type, " +
            "12 only adds the slideChange step of slideTracking, 13 only adds the declared type save_to_wallet " +
            "and 14 only adds request.acceptLanguage and expect.creative.metadata.language, " +
            "so a runner that executes 14 executes 13, 12, 11, 10, 9, 8, 7 and 6); " +
            "fixtureScenarios and their slideTracking run as unit tests in " +
            "FixtureScenariosTest, and a runner must refuse a schemaVersion it does not execute"
    }
}

/** Overrides the base URL of the Lead Generation scenarios (same name as the iOS runner). */
internal const val LG_BASE_URL_ENV = "ADMOAI_JOURNEY_E2E_LG_BASE_URL"

/** True for `localhost` and for a loopback IP literal (127.0.0.0/8, `::1`, bracketed or not). */
internal fun isLoopbackHost(host: String): Boolean {
    val h = host.removePrefix("[").removeSuffix("]").lowercase()
    if (h == "localhost") return true
    if (h == "::1" || h == "0:0:0:0:0:0:0:1") return true
    val octets = h.split(".")
    return octets.size == 4 && octets[0] == "127" && octets.all { o -> o.toIntOrNull()?.let { it in 0..255 } == true }
}

/**
 * The base URL the Lead Generation scenarios use. The engine builds `launchUrl` from the request's host
 * and keeps `http` only for a loopback host, and the SDK refuses a non-https launchUrl, so a runner that
 * reaches the contract stack at `localhost` would decode the descriptor as unsupported. Order: the
 * [env] override, else [base] when its host is already not loopback, else [base] with its host swapped
 * for [pickAddress] (scheme, port and path kept).
 */
internal fun lgBaseUrl(base: String, env: String?, pickAddress: () -> String?): String {
    if (!env.isNullOrBlank()) return env
    val uri = java.net.URI(base)
    val host = uri.host ?: error("the base URL $base has no host")
    if (!isLoopbackHost(host)) return base
    val address = pickAddress() ?: error(
        "the engine is reached at $base (a loopback host), which makes it mint http launchUrls the SDK " +
            "refuses, and this machine has no non-loopback IPv4 address to use instead; set " +
            "$LG_BASE_URL_ENV to the engine's non-loopback address or name"
    )
    return java.net.URI(uri.scheme, uri.userInfo, address, uri.port, uri.path, uri.query, uri.fragment).toString()
}

/** This machine's first IPv4 address on a non-loopback, up, non-virtual interface, or null. */
internal fun firstNonLoopbackIpv4(): String? = java.net.NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
    .filter { runCatching { it.isUp && !it.isLoopback && !it.isVirtual }.getOrDefault(false) }
    .flatMap { it.inetAddresses.toList() }
    .filterIsInstance<java.net.Inet4Address>()
    .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
    ?.hostAddress

internal fun manifestGroup(h: Harness, baseUrl: String, defaultVersion: String) {
    val manifest = loadManifest()
    // The live runner executes `scenarios` only. Version 2 added `fixtureScenarios` (offline, golden
    // decision-wire files): they run as unit tests, and a runner that read a newer manifest as if it
    // were version 1 would silently skip half of it.
    val schemaVersion = manifest.int("schemaVersion")
    checkSchemaVersion(schemaVersion)
    val scenarios = manifest["scenarios"]!!.jsonArray
    // The engine mints an https launchUrl only off a loopback host, so the Lead Generation scenarios
    // are addressed by this machine's own address; every other scenario keeps the normal base.
    val lgBase = runCatching { lgBaseUrl(baseUrl, System.getenv(LG_BASE_URL_ENV), ::firstNonLoopbackIpv4) }
    lgBase.onSuccess {
        println("Lead Generation scenarios → $it (non-loopback: the engine mints https launchUrls only off loopback)")
    }
    for (element in scenarios) {
        val entry = element.jsonObject
        h.scenario(entry.str("id")!!, entry.str("title")!!) {
            val isLeadGeneration = (entry["request"] as? JsonObject)?.containsKey("interactiveExperience") == true
            val base = if (isLeadGeneration) lgBase.getOrThrow() else baseUrl
            runManifestScenario(entry, base, defaultVersion)
        }
    }
}

private fun reconfigure(
    baseUrl: String,
    apiVersion: String?,
    engine: HttpClientEngine = CIO.create(),
    defaultLanguage: String = SHARED_LANGUAGE
) {
    // configure() rather than initialize(): it swaps config on the running singleton without
    // resetting session state, which is exactly the distinction Wave 2 introduced.
    runBlocking {
        Admoai.getInstance().configure(
            SDKConfig(
                baseUrl = baseUrl,
                apiVersion = apiVersion,
                enableLogging = false,
                defaultLanguage = defaultLanguage,
                networkClientEngine = engine
            )
        )
    }
    Admoai.getInstance().logSink = { _, _, _ -> }
}

private fun runManifestScenario(entry: JsonObject, baseUrl: String, defaultVersion: String) {
    val request = entry["request"]!!.jsonObject
    val expect = entry["expect"]!!.jsonObject
    refuseUnknownKeys("${entry.str("id")} request", request.keys, EXECUTED_REQUEST_KEYS)
    refuseUnknownKeys("${entry.str("id")} expect", expect.keys, EXECUTED_EXPECT_KEYS)

    val version = manifestApiVersion(request.str("apiVersion"), defaultVersion)
    val language = manifestLanguage(entry.str("id")!!, request["acceptLanguage"])
    val pinTracking = entry["pinTracking"] as? JsonObject
    val slideTracking = entry["slideTracking"] as? JsonObject
    val latencyPair = entry["latencyPair"] as? JsonObject
    if (latencyPair != null) {
        refuseUnknownKeys("${entry.str("id")} latencyPair", latencyPair.keys, EXECUTED_LATENCY_PAIR_KEYS)
        expect(expect.str("outcome") == "served", "${entry.str("id")}: a latencyPair requires expect.outcome served")
    }
    if (slideTracking != null) {
        refuseUnknownKeys("${entry.str("id")} slideTracking", slideTracking.keys, setOf("steps", "expect"))
        expect(
            expect.str("outcome") == "served" && (expect["creative"] as? JsonObject)?.containsKey("slides") == true,
            "${entry.str("id")}: a live slideTracking requires expect.outcome served and expect.creative.slides"
        )
    }
    if (pinTracking != null || slideTracking != null || latencyPair != null) {
        // The SDK's own transport, recorded: every tracking GET it sends is observed on its way to
        // the real engine, which is the only place "sent once" can be proven.
        reconfigure(baseUrl, version, BeaconRecorder.engine(), language)
    } else {
        reconfigure(baseUrl, version, defaultLanguage = language)
    }

    // `request.device` is applied for this scenario only; the previous config is put back in `finally`.
    val previousDevice = Admoai.getInstance().getDeviceConfig()
    try {
        applyManifestDevice(entry.str("id")!!, request["device"])
        val builder = Admoai.getInstance().createRequestBuilder()
        for (p in (request["placements"] as JsonArray)) {
            val placement = p.jsonObject
            builder.addPlacement(
                key = placement.str("key")!!,
                count = placement.int("count"),
                format = when (placement.str("format")) {
                    "native" -> PlacementFormat.NATIVE
                    "video" -> PlacementFormat.VIDEO
                    else -> null
                },
                advertiserId = placement.str("advertiserId"),
                templateId = placement.str("templateId")
            )
        }
        applyCustom(builder, entry.str("id")!!, request["custom"])
        // After reconfigure(): configure() keeps the opt-in (it swaps config, not session state), but
        // the opt-in is applied last so nothing above can reset it before the request is built.
        applyInteractiveExperience(entry.str("id")!!, request["interactiveExperience"])
        request.str("session")?.let { builder.setSessionId(freshSession(entry.str("id")!!.lowercase())) }
        request.str("journeyOpt")?.let {
            builder.setJourneyOpt(if (it == "in") JourneyOpt.OPT_IN else JourneyOpt.OPT_OUT)
        }
        // Sponsored Pin: a radius or a bounds search (epic #3138).
        (request["distance"] as? JsonObject)?.let { d ->
            val lat = d.dbl("latitude")!!
            val lng = d.dbl("longitude")!!
            val limit = d.int("limit")
            val bounds = d["bounds"] as? JsonObject
            if (bounds != null) {
                builder.setDistanceTargeting(
                    latitude = lat,
                    longitude = lng,
                    bounds = DistanceBounds(
                        north = bounds.dbl("north")!!,
                        south = bounds.dbl("south")!!,
                        east = bounds.dbl("east")!!,
                        west = bounds.dbl("west")!!
                    ),
                    limit = limit
                )
            } else {
                builder.setDistanceTargeting(
                    latitude = lat,
                    longitude = lng,
                    radiusMeters = d.dbl("radius")!!,
                    limit = limit
                )
            }
        }

        val outcome = expect.str("outcome")!!

        // --- error outcomes ---------------------------------------------------------------
        if (outcome == "error") {
            val expectedError = expect["error"]!!.jsonObject
            val kind = expectedError.str("kind")!!
            try {
                val built = builder.build()
                expectInteractiveExperienceOnWire(entry.str("id")!!, request["interactiveExperience"], builder)
                runBlocking { Admoai.getInstance().requestAds(built).first() }
                expect(false, "the request is rejected (it succeeded instead)")
            } catch (e: AdMoaiConfigurationException) {
                expect(kind == "local", "a local SDK error is expected for this scenario (got $e)")
                return
            } catch (e: AdMoaiValidationException) {
                expect(kind != "local", "the SDK rejects this before any network call")
                expectedError.int("code")?.let { code ->
                    expect(
                        e.errors.any { it.code == code },
                        "the engine error code is $code (got ${e.errors.map { it.code }})"
                    )
                }
                return
            }
            return
        }

        // --- served / no-ad ---------------------------------------------------------------
        val built = builder.build()
        expectInteractiveExperienceOnWire(entry.str("id")!!, request["interactiveExperience"], builder)
        val response = runBlocking { Admoai.getInstance().requestAds(built).first() }
        val receivedAtMillis = System.currentTimeMillis()
        val decisions = response.data ?: emptyList()

        expect.int("decisions")?.let {
            expect(
                decisions.size == it,
                "the response carries $it decision(s) (got ${decisions.size})"
            )
        }
        if (expect.bool("decisionsMatchRequest") == true) {
            val requested = (request["placements"] as JsonArray).map { it.jsonObject.str("key")!! }.toSet()
            val returned = decisions.map { it.placement }.toSet()
            expect(requested == returned, "every requested placement is keyed back: $requested vs $returned")
        }

        expect(decisions.isNotEmpty(), "at least one decision is returned")
        val decision = decisions.first()
        val creatives = decision.creatives

        if (outcome == "noAd") {
            expect(creatives.isEmpty(), "the decision is a clean no-ad (got ${creatives.size} creatives)")
            return
        }
        expect(creatives.isNotEmpty(), "a creative is served on ${decision.placement}")

        expect.int("creativesAtMost")?.let {
            expect(creatives.size <= it, "at most $it creatives are returned (got ${creatives.size})")
        }
        if (expect.bool("creativesDistinct") == true && creatives.size > 1) {
            val ids = creatives.mapNotNull { it.metadata?.creativeId }
            expect(ids.toSet().size == ids.size, "the returned creatives are distinct (got $ids)")
        }

        (expect["creative"] as? JsonObject)?.let { assertCreative(creatives.first(), it, receivedAtMillis) }
        slideTracking?.let {
            val note = runSlideTracking(entry.str("id")!!, it, creatives.first())
            println("          · ${entry.str("id")}: $note")
        }
        latencyPair?.let {
            val note = runLatencyPair(entry.str("id")!!, it) {
                runBlocking { Admoai.getInstance().requestAds(built).first() }
                    .data.orEmpty().firstOrNull()?.creatives?.firstOrNull()
            }
            println("          · ${entry.str("id")}: $note")
        }
        pinTracking?.let {
            val note = runPinTracking(it, creatives.first().matchedPoints) {
                runBlocking { Admoai.getInstance().requestAds(built).first() }
                    .data.orEmpty().firstOrNull()?.creatives?.firstOrNull()?.matchedPoints.orEmpty()
            }
            println("          · ${entry.str("id")}: $note")
        }
    } finally {
        // Restore the suite-wide version so later hand-written groups are unaffected.
        reconfigure(baseUrl, defaultVersion)
        Admoai.getInstance().setDeviceConfig(previousDevice)
        resetInteractiveExperience()
    }
}

/**
 * Every `request` key this runner executes. Same reason as [EXECUTED_EXPECT_KEYS]: a key outside
 * this set FAILS the scenario instead of being silently left out of the request it describes.
 */
internal val EXECUTED_REQUEST_KEYS = setOf(
    "apiVersion",
    "placements",
    "custom",
    "session",
    "journeyOpt",
    "distance",
    "device",
    "interactiveExperience",
    "acceptLanguage"
)

/** The language every request goes out with when its scenario names none (`Accept-Language`). */
internal const val SHARED_LANGUAGE = "en"

/**
 * The SDK `defaultLanguage` for a scenario's `request.acceptLanguage` (schemaVersion 14): absent → the
 * shared language, a language code ("fr", "pt-BR") → that code, set as the SDK's own setting so it goes
 * out as `Accept-Language` through the SDK. There is no "send none" value: an iOS app that sets no
 * language sends the system's languages, so that case has no single outcome across the SDKs and lives in
 * the hand-written suites (adhub#10042). Anything else fails the scenario.
 */
internal fun manifestLanguage(id: String, raw: JsonElement?): String {
    if (raw == null) return SHARED_LANGUAGE
    val code = (raw as? JsonPrimitive)?.takeIf { it.isString }?.content
    expect(
        code != null && LANGUAGE_CODE.matches(code),
        "$id: request.acceptLanguage must be a language code such as \"fr\" or \"pt-BR\" (got $raw); " +
            "this runner cannot send a request with no language (adhub#10042)"
    )
    return code!!
}

private val LANGUAGE_CODE = Regex("^[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*$")

internal val EXECUTED_CUSTOM_ENTRY_KEYS = setOf("key", "value")
internal val EXECUTED_DEVICE_KEYS = setOf("carrier", "category")
internal val EXECUTED_INTERACTIVE_EXPERIENCE_KEYS = setOf("supported", "availableAttributeKeys", "supportedTypes")

/** The experience types a manifest may declare (closed list, schemaVersion 10), in the order the SDK sends them. */
internal val DECLARABLE_EXPERIENCE_TYPES = listOf("lead_generation", "preference_collector", "save_to_wallet")

/** What the SDK's own wire encoding does with a request (same settings as the SDK's API service). */
private val wireJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
    explicitNulls = false
    coerceInputValues = true
}

/**
 * Applies `request.interactiveExperience` through the SDK's public opt-in API, never as raw JSON.
 * `supported: true` opts in. `supported: false` is an app that does not declare support: the SDK
 * has no way to send `false` (an app that does not opt in omits the extension, which the engine
 * treats the same), so the runner leaves the opt-in off and [expectInteractiveExperienceOnWire]
 * proves the extension is absent. The JVM has no WebView, so the secure-form-surface seam is forced available;
 * without it the SDK would omit the extension and the scenario would pass without testing anything.
 * No-op when absent. Undo with [resetInteractiveExperience].
 */
internal fun applyInteractiveExperience(id: String, element: JsonElement?) {
    if (element == null) return
    val ie = element as? JsonObject
    expect(ie != null, "$id request.interactiveExperience must be a JSON object")
    refuseUnknownKeys("$id request.interactiveExperience", ie!!.keys, EXECUTED_INTERACTIVE_EXPERIENCE_KEYS)
    val supported = ie["supported"] as? JsonPrimitive
    expect(
        supported != null && !supported.isString && supported.booleanOrNull != null,
        "$id request.interactiveExperience.supported must be JSON true or false"
    )
    val names = ie["availableAttributeKeys"] as? JsonArray
    expect(names != null, "$id request.interactiveExperience.availableAttributeKeys must be a JSON array")
    val keys = names!!.mapIndexed { index, name ->
        val text = (name as? JsonPrimitive)?.takeIf { it.isString }?.content
        expect(text != null, "$id request.interactiveExperience.availableAttributeKeys[$index] must be a string")
        val key = StandardAttributeKey.fromWireName(text!!)
        expect(
            key != null,
            "$id request.interactiveExperience.availableAttributeKeys[$index] is not a standard attribute key"
        )
        key!!
    }.toSet()
    val types = declaredTypes(id, ie)
    expect(
        keys.isEmpty() || "lead_generation" in types,
        "$id request.interactiveExperience.availableAttributeKeys needs lead_generation among supportedTypes"
    )
    // Not declaring support: the app never calls enableInteractiveExperiences nor its siblings.
    if (supported!!.booleanOrNull == false) {
        expect(
            ie["supportedTypes"] == null,
            "$id request.interactiveExperience.supportedTypes needs supported: true"
        )
        return
    }
    val sdk = Admoai.getInstance()
    sdk.secureFormSurfaceAvailable = { true }
    if ("preference_collector" in types) sdk.enablePreferenceCollector()
    if ("save_to_wallet" in types) sdk.enableSaveToWallet()
    if ("lead_generation" !in types) return
    sdk.enableInteractiveExperiences(object : LeadFormValueProvider {
        override fun availableKeys(): Set<StandardAttributeKey> = keys

        // The manifest asserts the decision only; no form is opened, so no value is ever asked for.
        override fun lookUpValues(keys: Set<StandardAttributeKey>, completion: LeadFormValues) =
            completion.complete(emptyMap())
    })
}

/** Turns the opt-in off and puts the real secure-form-surface check back, so later scenarios are unaffected. */
internal fun resetInteractiveExperience() {
    val sdk = Admoai.getInstance()
    sdk.disableInteractiveExperiences()
    sdk.disablePreferenceCollector()
    sdk.disableSaveToWallet()
    sdk.secureFormSurfaceAvailable = SecureFormSurface::isAvailable
}

/**
 * The experience types `request.interactiveExperience` declares: `supportedTypes` when present (a
 * non-empty array of distinct names from [DECLARABLE_EXPERIENCE_TYPES], schemaVersion 10), otherwise
 * Lead Generation only, which is what an absent list means to the engine.
 */
internal fun declaredTypes(id: String, ie: JsonObject): Set<String> {
    val raw = ie["supportedTypes"] ?: return setOf("lead_generation")
    val list = raw as? JsonArray
    expect(
        list != null && list.isNotEmpty(),
        "$id request.interactiveExperience.supportedTypes must be a non-empty array"
    )
    val names = list!!.mapIndexed { index, el ->
        val name = (el as? JsonPrimitive)?.takeIf { it.isString }?.content
        expect(
            name in DECLARABLE_EXPERIENCE_TYPES,
            "$id request.interactiveExperience.supportedTypes[$index] must be one of $DECLARABLE_EXPERIENCE_TYPES"
        )
        name!!
    }
    expect(names.toSet().size == names.size, "$id request.interactiveExperience.supportedTypes must be distinct")
    return names.toSet()
}

/**
 * Proves the request body the SDK would send carries the manifest's declaration, in catalog order
 * (the order the SDK emits), or no extension at all for `supported: false`. No-op when the scenario
 * has no `interactiveExperience`.
 */
internal fun expectInteractiveExperienceOnWire(id: String, element: JsonElement?, builder: DecisionRequestBuilder) {
    if (element == null) return
    val body = wireJson.parseToJsonElement(
        wireJson.encodeToString(Admoai.getInstance().prepareFinalDecisionRequest(builder.build()))
    ).jsonObject
    val actual = body["interactiveExperience"]
    if ((element as JsonObject)["supported"]?.jsonPrimitive?.booleanOrNull == false) {
        expect(actual == null, "$id: an app that does not declare support sends no interactiveExperience (got $actual)")
        return
    }
    val wanted = element["availableAttributeKeys"]!!.jsonArray
        .map { (it as JsonPrimitive).content }.toSet()
    val expected = StandardAttributeKey.entries.map { it.wireName }.filter { it in wanted }
    // Lead Generation alone is sent with no supportedTypes (absent means lead forms only, byte for
    // byte what earlier SDKs sent); once anything else is declared every declared type is listed.
    val types = declaredTypes(id, element)
    val fields = mutableMapOf<String, JsonElement>(
        "supported" to JsonPrimitive(true),
        "availableAttributeKeys" to JsonArray(expected.map(::JsonPrimitive))
    )
    if (types != setOf("lead_generation")) {
        fields["supportedTypes"] = JsonArray(DECLARABLE_EXPERIENCE_TYPES.filter { it in types }.map(::JsonPrimitive))
    }
    val want = JsonObject(fields)
    expect(actual == want, "$id: the request body carries interactiveExperience $want (got $actual)")
}

/**
 * Applies `request.custom`. A `value` is a JSON string or a JSON array of strings, sent exactly as
 * the manifest says: the engine's answer is what the scenario asserts, so no SDK-side validation.
 */
internal fun applyCustom(builder: DecisionRequestBuilder, id: String, custom: JsonElement?) {
    if (custom == null) return
    val entries = custom as? JsonArray
    expect(entries != null, "$id request.custom must be a JSON array")
    for (element in entries!!) {
        val c = element as? JsonObject
        expect(c != null, "$id request.custom entries must be JSON objects (got $element)")
        refuseUnknownKeys("$id request.custom entry", c!!.keys, EXECUTED_CUSTOM_ENTRY_KEYS)
        val key = c.str("key")
        expect(key != null, "$id request.custom entry has no string \"key\"")
        when (val value = c["value"]) {
            is JsonPrimitive -> {
                expect(
                    value.isString,
                    "$id request.custom \"$key\": value must be a string or an array of strings (got $value)"
                )
                builder.addCustomTarget(key!!, value.content)
            }

            is JsonArray -> {
                val allStrings = value.all { it is JsonPrimitive && it.isString }
                expect(allStrings, "$id request.custom \"$key\": an array value must hold only strings (got $value)")
                builder.addCustomTarget(key!!, value)
            }

            else -> expect(
                false,
                "$id request.custom \"$key\": value must be a string or an array of strings (got $value)"
            )
        }
    }
}

/**
 * Lays `request.device` over the SDK's current device config, as an app setting carrier and category
 * by hand would; the other device fields (language, model, OS) are kept. No-op when absent or `{}`.
 */
internal fun applyManifestDevice(id: String, device: JsonElement?) {
    val sdk = Admoai.getInstance()
    deviceConfigFrom(id, device, sdk.getDeviceConfig())?.let { sdk.setDeviceConfig(it) }
}

/**
 * The SDK `apiVersion` for a scenario's `request.apiVersion`: absent → the run's default, `"none"` →
 * no apiVersion at all (so no `X-Decision-Version` header is sent), anything else verbatim.
 */
internal fun manifestApiVersion(raw: String?, defaultVersion: String?): String? = when (raw) {
    null -> defaultVersion
    "none" -> null
    else -> raw
}

/**
 * Parses `request.device` into the [DeviceConfig] the scenario runs under: [base] (or an empty config)
 * with the manifest's carrier and category. Null when absent or `{}`.
 */
internal fun deviceConfigFrom(id: String, device: JsonElement?, base: DeviceConfig? = null): DeviceConfig? {
    if (device == null) return null
    val d = device as? JsonObject
    expect(d != null, "$id request.device must be a JSON object (got $device)")
    refuseUnknownKeys("$id request.device", d!!.keys, EXECUTED_DEVICE_KEYS)
    // `{}` means "no manual device configuration" (AS8): keep the harness's own config.
    if (d.isEmpty()) return null
    val carrier = d["carrier"]?.let {
        expect(it is JsonPrimitive && it.isString, "$id request.device.carrier must be a string (got $it)")
        (it as JsonPrimitive).content
    }
    val category = d["category"]?.let {
        expect(it is JsonPrimitive && it.isString, "$id request.device.category must be a string (got $it)")
        val raw = (it as JsonPrimitive).content
        val found = DeviceCategory.values().firstOrNull { c -> c.wireValue == raw }
        expect(found != null, "$id request.device.category \"$raw\" is not one of phone, tablet, other")
        found
    }
    return (base ?: DeviceConfig()).copy(carrier = carrier, category = category)
}

// ---- Sponsored Pin tracking (adhub#4410) ----
//
// `pinTracking` replays what a map does with the pins it was served, through the SDK's real
// point-tracking calls, and asserts what actually reached the engine. The semantics are the
// manifest's, so all three interpreters implement them identically:
//
// - Steps run in order against the pins of the CURRENT response — the first creative of the
//   first decision. `{"newResponse": true}` sends the scenario's request again and makes its pins
//   current.
// - `{"views": "all"}` → `trackPointViews(all)`; `{"views": {"from": a, "to": b}}` →
//   `trackPointViews(pins[a until b])`; `{"view": i}` → `trackPointView(pins[i])`; `{"tap": i}` and
//   `{"click": i}` → `trackPointTap` / `trackPointClick` on `pins[i]`.
// - Expected beacons are derived from the steps: every view URL of every pin a view step named,
//   once; every tap/click URL, once per call naming it. The runner waits for that many tracking
//   GETs, then a further 1.5 s so a duplicate arriving late is still caught.
// - `viewsOncePerResponse`: each expected view URL was sent exactly once, and no view URL of a
//   pin the app never showed was sent. `interactionsEveryCall`: each tap/click URL was sent once
//   per call. `newResponseHasNewViewUrls`: no view URL repeats across responses.
//   `engineAcceptsEveryBeacon`: the engine answered every tracking GET with a status below 400.
//   Always: the total number of tracking GETs equals the expected total — nothing stray.

/**
 * A Ktor engine that records every request the SDK makes and forwards it, unchanged, to the real
 * engine — the Kotlin counterpart of iOS's `RecordingURLProtocol` and Flutter's `RecordingClient`.
 * The forwarder never follows a redirect, the same as the SDK: a click's `302` is the engine's
 * answer, and following it would fetch the advertiser's page and record that status instead.
 */
private object BeaconRecorder {
    val sent: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val answered: MutableList<Pair<String, Int>> = Collections.synchronizedList(mutableListOf())

    private val forwarder = HttpClient(CIO) {
        followRedirects = false
        expectSuccess = false
    }

    private val unsafe =
        setOf(HttpHeaders.ContentLength, HttpHeaders.ContentType, HttpHeaders.Host, HttpHeaders.TransferEncoding)

    fun clear() {
        sent.clear()
        answered.clear()
    }

    fun tracking(): List<String> = synchronized(sent) { sent.filter { "/v1/tracking" in it } }

    fun trackingAnswers(): List<Pair<String, Int>> =
        synchronized(answered) { answered.filter { "/v1/tracking" in it.first } }

    fun engine(): HttpClientEngine = MockEngine { request ->
        val url = request.url.toString()
        sent += url
        try {
            val upstream = forwarder.request(url) {
                method = request.method
                request.headers.forEach { name, values ->
                    if (unsafe.none { it.equals(name, ignoreCase = true) }) values.forEach { header(name, it) }
                }
                val bytes = request.body.toByteArray()
                if (bytes.isNotEmpty()) setBody(ByteArrayContent(bytes, request.body.contentType))
            }
            answered += url to upstream.status.value
            respond(
                content = upstream.readRawBytes(),
                status = upstream.status,
                headers = headersOf(HttpHeaders.ContentType, upstream.contentType()?.toString() ?: "application/json")
            )
        } catch (e: Exception) {
            answered += url to -1
            throw e
        }
    }
}

/** Runs [pinTracking]'s steps through the SDK and returns a one-line note of what was sent. */
private fun runPinTracking(
    pinTracking: JsonObject,
    served: List<MatchedPoint>,
    fetchAgain: () -> List<MatchedPoint>
): String {
    val sdk = Admoai.getInstance()
    val responses = mutableListOf(served)
    val expectedViews = mutableSetOf<String>()
    val expectedInteractions = mutableMapOf<String, Int>()

    fun pick(i: Int): MatchedPoint {
        val pins = responses.last()
        expect(i < pins.size, "the response carries a pin at index $i (got ${pins.size})")
        return pins[i]
    }

    // The decision that served this scenario went through the recorder too; only beacons count.
    BeaconRecorder.clear()
    for (element in pinTracking["steps"]!!.jsonArray) {
        val step = element.jsonObject
        if (step.bool("newResponse") == true) {
            val pins = fetchAgain()
            expect(pins.isNotEmpty(), "the new decision response carries pins")
            responses += pins
        }
        step["views"]?.let { views ->
            val pins = responses.last()
            val slice = if (views is JsonPrimitive) {
                expect(views.content == "all", "views is \"all\" or {from, to}")
                pins
            } else {
                val range = views.jsonObject
                val from = range.int("from")!!
                val to = range.int("to")!!
                expect(to <= pins.size, "the response carries $to pins (got ${pins.size})")
                pins.subList(from, to)
            }
            sdk.trackPointViews(slice)
            slice.forEach { p -> p.tracking?.views.orEmpty().forEach { expectedViews += withoutTimingValues(it.url) } }
        }
        step.int("view")?.let { i ->
            val p = pick(i)
            sdk.trackPointView(p)
            p.tracking?.views.orEmpty().forEach { expectedViews += withoutTimingValues(it.url) }
        }
        step.int("tap")?.let { i ->
            val p = pick(i)
            sdk.trackPointTap(p)
            p.tracking?.taps.orEmpty().forEach { expectedInteractions.merge(withoutTimingValues(it.url), 1, Int::plus) }
        }
        step.int("click")?.let { i ->
            val p = pick(i)
            sdk.trackPointClick(p)
            p.tracking?.clicks.orEmpty().forEach {
                expectedInteractions.merge(withoutTimingValues(it.url), 1, Int::plus)
            }
        }
    }

    val expectedTotal = expectedViews.size + expectedInteractions.values.sum()
    expect(expectedTotal > 0, "the steps name at least one beacon to send")
    val deadline = System.currentTimeMillis() + 10_000
    while (BeaconRecorder.tracking().size < expectedTotal && System.currentTimeMillis() < deadline) Thread.sleep(50)
    Thread.sleep(1_500)
    val sent = BeaconRecorder.tracking().map(::withoutTimingValues)
    val counts = sent.groupingBy { it }.eachCount()
    val e = pinTracking["expect"]!!.jsonObject
    val servedPinUrls = responses.flatten().flatMap { p ->
        p.tracking?.views.orEmpty().map { it.url } + p.tracking?.taps.orEmpty().map { it.url } +
            p.tracking?.clicks.orEmpty().map { it.url }
    }
    val notExactAppend = BeaconRecorder.tracking().filter { url -> servedPinUrls.none { isServedPlusPair(url, it) } }
    expect(notExactAppend.isEmpty(), "every beacon sent is a served URL plus exactly its pair (got $notExactAppend)")

    if (e.bool("viewsOncePerResponse") == true) {
        val everyViewUrl = responses.flatten().flatMap { p ->
            p.tracking?.views.orEmpty().map { withoutTimingValues(it.url) }
        }.toSet()
        for (url in expectedViews) {
            expect(counts[url] == 1, "a shown pin's view beacon is sent exactly once (got ${counts[url] ?: 0})")
        }
        val unexpected = sent.toSet().intersect(everyViewUrl) - expectedViews
        expect(unexpected.isEmpty(), "no view beacon is sent for a pin the app never showed (got ${unexpected.size})")
    }
    if (e.bool("interactionsEveryCall") == true) {
        for ((url, times) in expectedInteractions) {
            expect(counts[url] == times, "a tap/click beacon is sent on every call: $times (got ${counts[url] ?: 0})")
        }
    }
    expect(
        sent.size == expectedTotal,
        "exactly $expectedTotal tracking GETs reach the engine, nothing stray (got ${sent.size})"
    )
    if (e.bool("newResponseHasNewViewUrls") == true) {
        expect(responses.size >= 2, "the steps fetched a second response")
        val perResponse = responses.map { pins ->
            pins.flatMap { p -> p.tracking?.views.orEmpty().map { it.url } }.toSet()
        }
        for (i in perResponse.indices) {
            for (j in perResponse.indices) {
                if (j >
                    i
                ) {
                    expect(
                        perResponse[i].intersect(perResponse[j]).isEmpty(),
                        "a new response mints new view URLs for the same pins"
                    )
                }
            }
        }
    }
    if (e.bool("engineAcceptsEveryBeacon") == true) {
        val answerDeadline = System.currentTimeMillis() + 10_000
        while (BeaconRecorder.trackingAnswers().size < sent.size &&
            System.currentTimeMillis() < answerDeadline
        ) {
            Thread.sleep(50)
        }
        checkEngineAcceptedEveryBeacon(sent.size, BeaconRecorder.trackingAnswers())
    }
    return "${responses.size} response(s), ${responses.map { it.size }} pins: ${expectedViews.size} view GET(s), " +
        "${expectedInteractions.values.sum()} tap/click GET(s), ${sent.size} sent in total"
}

/**
 * A live `slideTracking` replays what a Carousel does with its slides, through the SDK's real
 * helpers, on the creative the engine just served: `slideView: n` -> `trackSlideView`,
 * `slideClick: n` -> `trackSlideClick(slide, creative)` (n is the 1-based position),
 * `slideChange: {slide: n, change: user|automatic}` -> `trackSlideChange(slide, change)` (schemaVersion 12), `fireClick: null`
 * -> `fireClick(tracking)`. The beacons the SDK handed its network, in dispatch order (read through
 * `Admoai.beaconObserver`, as the fixture scenarios do), are mapped back to the creative's own slide
 * trackers and compared with `expect.beacons`; `engineAcceptsEveryBeacon` is the same check as
 * `pinTracking`'s. Clicks go through the recorder, which never follows the engine's 302.
 */
private fun runSlideTracking(id: String, slideTracking: JsonObject, creative: Creative): String {
    val sdk = Admoai.getInstance()
    val e = slideTracking["expect"]!!.jsonObject
    refuseUnknownKeys("$id slideTracking.expect", e.keys, EXECUTED_SLIDE_TRACKING_EXPECT_KEYS)
    val dispatched = Collections.synchronizedList(mutableListOf<String>())
    sdk.beaconObserver = { dispatched += it }
    try {
        // The decision that served this scenario went through the recorder too; only beacons count.
        BeaconRecorder.clear()
        for (element in slideTracking["steps"]!!.jsonArray) {
            val step = element.jsonObject
            refuseUnknownKeys("$id slideTracking step", step.keys, EXECUTED_SLIDE_TRACKING_STEP_KEYS)
            fun slideAt(position: Int): Slide = creative.slides.getOrNull(position - 1)
                ?: expectationFailure("$id: the creative has no slide at position $position")
            when (val action = parseSlideStep(id, step)) {
                is SlideStep.SlideView -> sdk.trackSlideView(slideAt(action.position))

                is SlideStep.SlideClick -> sdk.trackSlideClick(slideAt(action.position), creative)

                is SlideStep.Change -> {
                    val before = dispatched.size
                    sdk.trackSlideChange(slideAt(action.position), action.change)
                    // The beacons this one step dispatched, described: its view then its matching swipe.
                    val own = dispatched.toList().drop(before).map(::withoutTimingValues)
                        .map { describeBeacon(it, creative) ?: "an unknown beacon $it" }
                    checkSlideChangeStepBeacons(id, action, own)
                }

                is SlideStep.FireClick ->
                    if (action.key !=
                        null
                    ) {
                        sdk.fireClick(creative.tracking, action.key)
                    } else {
                        sdk.fireClick(creative.tracking)
                    }
            }
        }

        // Everything expected must have been dispatched; then a quiet moment proves nothing more is.
        val wanted = e["beacons"]?.jsonArray?.size ?: 0
        val deadline = System.currentTimeMillis() + 10_000
        while (BeaconRecorder.tracking().size < wanted && System.currentTimeMillis() < deadline) Thread.sleep(50)
        Thread.sleep(1_500)
        val sent = BeaconRecorder.tracking()
        checkDispatchedBeacons(id, e["beacons"], creative, dispatched.map(::withoutTimingValues))
        checkDispatchedExactAppend(id, creative, dispatched)
        expect(sent.size == wanted, "exactly $wanted tracking GETs reach the engine, nothing stray (got ${sent.size})")
        if (e.bool("engineAcceptsEveryBeacon") == true) {
            val answerDeadline = System.currentTimeMillis() + 10_000
            while (BeaconRecorder.trackingAnswers().size < sent.size && System.currentTimeMillis() < answerDeadline) {
                Thread.sleep(50)
            }
            checkEngineAcceptedEveryBeacon(sent.size, BeaconRecorder.trackingAnswers())
        }
        return "${creative.slides.size} slide(s): ${sent.size} beacon(s) sent"
    } finally {
        sdk.beaconObserver = null
    }
}

/** A `latencyPair` takes exactly these keys, and its `fire` items and `expect` keys are closed lists. */
internal val EXECUTED_LATENCY_PAIR_KEYS = setOf("responses", "fire", "expect")
internal val EXECUTED_LATENCY_PAIR_FIRE = setOf("impression", "click", "custom")
internal val EXECUTED_LATENCY_PAIR_EXPECT_KEYS = setOf(
    "everyBeaconCarriesPair",
    "samePairWithinResponse",
    "distinctIdAcrossResponses",
    "engineAcceptsEveryBeacon"
)

/**
 * A live `latencyPair` replays what an app does with the answers it is served: [fetch] makes the
 * scenario's request again (`responses` times, one after the other, through the public `requestAds`),
 * and for each answer the first creative's beacons in `fire` go out through the SDK's own helpers
 * (`impression` -> `fireImpression(tracking, "default")`, `click` -> `fireClick(tracking, "default")`
 * or the first click key, `custom` -> `fireCustomEvent` with the first custom key). What the SDK put
 * on the wire is judged by [checkLatencyPair].
 */
private fun runLatencyPair(id: String, latencyPair: JsonObject, fetch: () -> Creative?): String {
    val sdk = Admoai.getInstance()
    val e = latencyPair["expect"]!!.jsonObject
    refuseUnknownKeys("$id latencyPair.expect", e.keys, EXECUTED_LATENCY_PAIR_EXPECT_KEYS)
    requireBooleanExpectations(id, e)
    val fire = latencyPair["fire"]!!.jsonArray.map { (it as JsonPrimitive).content }
    refuseUnknownKeys("$id latencyPair.fire", fire.toSet(), EXECUTED_LATENCY_PAIR_FIRE)
    val responses = latencyPair.int("responses")!!
    val result = mutableListOf<LatencyResponse>()
    val answers = mutableListOf<Pair<String, Int>>()
    var sentTotal = 0
    repeat(responses) { n ->
        val creative = fetch() ?: expectationFailure("$id: response ${n + 1} served no creative")
        val tracking = creative.tracking
        val served = mutableListOf<String>()
        // The decision itself went through the recorder too; only the beacons count.
        BeaconRecorder.clear()
        for (item in fire) {
            when (item) {
                "impression" -> {
                    served += tracking.impressions.orEmpty().firstOrNull { it.key == "default" }?.url
                        ?: expectationFailure("$id: the creative serves no default impression beacon")
                    sdk.fireImpression(tracking, "default")
                }

                "click" -> {
                    val click =
                        tracking.clicks.orEmpty().let { all ->
                            all.firstOrNull { it.key == "default" }
                                ?: all.firstOrNull()
                        }
                            ?: expectationFailure("$id: the creative serves no click beacon")
                    served += click.url
                    sdk.fireClick(tracking, click.key)
                }

                else -> {
                    val custom = tracking.custom.orEmpty().firstOrNull()
                        ?: expectationFailure("$id: the creative serves no custom beacon")
                    served += custom.url
                    sdk.fireCustomEvent(tracking, custom.key)
                }
            }
        }
        val deadline = System.currentTimeMillis() + 10_000
        while (BeaconRecorder.tracking().size < fire.size && System.currentTimeMillis() < deadline) Thread.sleep(50)
        Thread.sleep(500)
        val sent = BeaconRecorder.tracking()
        val answerDeadline = System.currentTimeMillis() + 10_000
        while (BeaconRecorder.trackingAnswers().size < sent.size && System.currentTimeMillis() < answerDeadline) {
            Thread.sleep(50)
        }
        answers += BeaconRecorder.trackingAnswers()
        sentTotal += sent.size
        result += LatencyResponse(
            served = served,
            recorded = sent
        )
        expect(
            sent.size == fire.size,
            "response ${n + 1}: exactly ${fire.size} tracking GETs reach the engine (got ${sent.size})"
        )
    }
    val failures = checkLatencyPair(
        result,
        everyBeaconCarriesPair = e.bool("everyBeaconCarriesPair") == true,
        samePairWithinResponse = e.bool("samePairWithinResponse") == true,
        distinctIdAcrossResponses = e.bool("distinctIdAcrossResponses") == true
    )
    expect(failures.isEmpty(), "latencyPair: " + failures.joinToString("; "))
    if (e.bool("engineAcceptsEveryBeacon") == true) checkEngineAcceptedEveryBeacon(sentTotal, answers)
    return "$responses response(s), ${fire.size} beacon(s) each, $sentTotal sent in total"
}

/**
 * Every `expect` key this runner executes. A key outside these sets FAILS the scenario: the runner
 * reads keys one by one, so without this guard a newer manifest's key would be silently ignored and
 * the scenario would pass on a claim nobody checked.
 */
internal val EXECUTED_EXPECT_KEYS = setOf(
    "outcome",
    "decisions",
    "decisionsMatchRequest",
    "creativesAtMost",
    "creativesDistinct",
    "creative",
    "error"
)

internal val EXECUTED_CREATIVE_KEYS = setOf(
    "requireMetadata", "priorityIn", "requireAdvertiser", "requireTemplate", "requireContents", "journey",
    "formatEquals", "deliveryEquals", "impressions", "matchedPointsAtLeast", "matchedPointsEquals",
    "matchedPointsNone", "matchedPointsNearestFirst", "matchedPointsWellFormed", "matchedPointsHaveBeacons",
    "matchedPointsHaveClickUrl", "clicksAtLeast", "videoEventCount", "videoEventKeys", "requireVastTagUrl",
    "requireVastXmlDecodes", "metadataIsSkippable", "skipOffsetSecondsEquals", "helperIsSkippable",
    "helperSkipOffsetEquals", "endCardModeEquals",
    // schemaVersion 4: the standard formats, same semantics as the fixture scenarios' keys
    "metadata", "templateKey", "contentKeys", "styleIn", "journeyStageKey",
    // schemaVersion 5: the Carousel, same semantics as the fixture scenarios' keys
    "slides", "clickKeys",
    // schemaVersion 8: the Lead Generation descriptor the creative carries
    "interactiveExperience"
)

/** A live `slideTracking` takes exactly these keys; `thirdPartyBeacons` is not allowed on it. */
internal val EXECUTED_SLIDE_TRACKING_EXPECT_KEYS = setOf("beacons", "engineAcceptsEveryBeacon")
internal val EXECUTED_SLIDE_TRACKING_STEP_KEYS = setOf("slideView", "slideClick", "fireClick", "slideChange")

/** Fails when [keys] holds a key this runner does not execute. */
internal fun refuseUnknownKeys(where: String, keys: Set<String>, executed: Set<String>) {
    val unknown = keys - executed
    expect(
        unknown.isEmpty(),
        "$where names ${unknown.sorted()}, which this runner does not execute (it would pass unchecked)"
    )
}

private val ULID_BODY = "[0-9A-HJKMNP-TV-Z]{26}"

/**
 * `expect.creative.interactiveExperience` (schemaVersion 8; 11 adds `preference_collector`), read decoded
 * through the SDK, never raw JSON. `false` means the creative carries no descriptor. An object names the
 * `type`: a `lead_generation` one also names the ordered `prefillAttributeKeys`; a `preference_collector`
 * one names nothing else, and the survey must expose no prefill keys. Either way the form the creative
 * opens ([Creative.formExperience]) must be well-formed.
 */
internal fun checkInteractiveExperience(want: JsonElement, creative: Creative, receivedAtMillis: Long) {
    val actual = creative.interactiveExperience
    if (want is JsonPrimitive && want.booleanOrNull == false) {
        expect(actual == null, "the creative carries no interactiveExperience (got $actual)")
        return
    }
    expect(want is JsonObject, "expect.creative.interactiveExperience must be an object or false (got $want)")
    val spec = want as JsonObject
    val type = spec.str("type")
    expect(type != null, "expect.creative.interactiveExperience.type must be a string")
    when (type) {
        FormExperienceType.LEAD_GENERATION.wireName -> {
            refuseUnknownKeys("expect.creative.interactiveExperience", spec.keys, setOf("type", "prefillAttributeKeys"))
            expect(
                actual is InteractiveExperience.LeadGeneration,
                "the creative carries a lead_generation interactiveExperience (got $actual)"
            )
            val lead = actual as InteractiveExperience.LeadGeneration
            val prefill = (spec["prefillAttributeKeys"] as? JsonArray)?.map { it.jsonPrimitive.content }
            expect(prefill != null, "expect.creative.interactiveExperience.prefillAttributeKeys must be an array")
            val got = lead.prefillAttributeKeys.map { it.wireName }
            expect(got == prefill, "prefillAttributeKeys is $prefill, in that order (got $got)")
        }

        FormExperienceType.PREFERENCE_COLLECTOR.wireName -> {
            refuseUnknownKeys("expect.creative.interactiveExperience", spec.keys, setOf("type"))
            // The only public prefill surface is LeadGeneration.prefillAttributeKeys: a survey never reads as one.
            expect(
                actual is InteractiveExperience.Unsupported && actual.type == type,
                "the creative carries a preference_collector interactiveExperience with no prefill keys (got $actual)"
            )
        }

        else -> expect(false, "expect.creative.interactiveExperience.type \"$type\" is an unknown type")
    }
    val form = creative.formExperience
    expect(form != null, "the creative opens a form (formExperience is null for $actual)")
    form!!
    expect(form.type.wireName == type, "formExperience.type is $type (got ${form.type})")
    expect(Regex("^form_$ULID_BODY$").matches(form.formId), "formId is a form id (got ${form.formId})")
    expect(
        Regex("^form_version_$ULID_BODY$").matches(form.preparedVersionId),
        "preparedVersionId is a form version id (got ${form.preparedVersionId})"
    )
    expect(
        Regex("^form_instance_$ULID_BODY$").matches(form.formInstanceId),
        "formInstanceId is a form instance id (got ${form.formInstanceId})"
    )
    val launch = runCatching { java.net.URI(form.launchUrl) }.getOrNull()
    expect(
        launch != null && launch.isAbsolute && launch.scheme == "https" && !launch.host.isNullOrEmpty() &&
            launch.rawQuery == null && launch.rawFragment == null,
        "launchUrl is an absolute https URL with a host and no query or fragment (got ${form.launchUrl}); " +
            "the engine was likely reached on a loopback host, which makes it mint http: set $LG_BASE_URL_ENV"
    )
    expect(form.preparationToken.isNotEmpty(), "preparationToken is non-empty")
    expect(
        form.expiresAtEpochMillis > receivedAtMillis,
        "expiresAt is after the response was received (${form.expiresAtEpochMillis} vs $receivedAtMillis)"
    )
}

internal fun assertCreative(creative: Creative, e: JsonObject, receivedAtMillis: Long = System.currentTimeMillis()) {
    refuseUnknownKeys("expect.creative", e.keys, EXECUTED_CREATIVE_KEYS)
    e["interactiveExperience"]?.let { checkInteractiveExperience(it, creative, receivedAtMillis) }
    e["metadata"]?.let { checkMetadata("creative", it, creative) }
    e["templateKey"]?.let { checkTemplateKey("creative", it, creative) }
    e["contentKeys"]?.let { checkContentKeys("creative", it, creative) }
    e["styleIn"]?.let { checkStyleIn("creative", it, creative) }
    e["journeyStageKey"]?.let { checkJourneyStageKey("creative", it, creative) }
    e["slides"]?.let { checkSlides("creative", it, creative) }
    e["clickKeys"]?.let { checkClickKeys("creative", it, creative) }
    if (e.bool("requireMetadata") == true) {
        val m = creative.metadata
        expect(m != null, "the creative carries a metadata block")
        expect(m!!.adId.isNotEmpty(), "metadata.adId is non-empty")
        expect(m.creativeId.isNotEmpty(), "metadata.creativeId is non-empty")
        expect(m.placementId.isNotEmpty(), "metadata.placementId is non-empty")
        expect(m.templateId.isNotEmpty(), "metadata.templateId is non-empty")
    }
    (e["priorityIn"] as? JsonArray)?.let { allowed ->
        val names = allowed.map { it.jsonPrimitive.content }
        val actual = creative.metadata?.priority?.name?.lowercase()
        expect(actual != null && names.contains(actual), "priority is one of $names (got $actual)")
    }
    if (e.bool("requireAdvertiser") == true) {
        val a = creative.advertiser
        expect(!a.name.isNullOrEmpty(), "advertiser.name is non-empty")
        expect(!a.legalName.isNullOrEmpty(), "advertiser.legalName is non-empty")
        expect(!a.logoUrl.isNullOrEmpty(), "advertiser.logoUrl is non-empty")
    }
    if (e.bool("requireTemplate") == true) {
        expect(!creative.template?.key.isNullOrEmpty(), "template.key is non-empty")
    }
    if (e.bool("requireContents") == true) {
        expect(creative.contents.hasContents(), "the creative carries content fields")
    }
    e.bool("journey")?.let {
        expect(creative.isJourneyAd() == it, "isJourneyAd is $it (got ${creative.isJourneyAd()})")
    }
    e.str("formatEquals")?.let {
        expect(creative.metadata?.format == it, "metadata.format is \"$it\" (got ${creative.metadata?.format})")
    }
    e.str("deliveryEquals")?.let {
        expect(creative.delivery == it, "delivery is \"$it\" (got ${creative.delivery})")
    }
    when (e.str("impressions")) {
        "required" -> expect(
            !creative.tracking.impressions.isNullOrEmpty(),
            "an impression URL is exposed"
        )

        "forbidden" -> expect(
            creative.tracking.impressions.isNullOrEmpty(),
            "NO engine-side impression URL is exposed (VAST owns it; both would double-count)"
        )
    }
    // --- Sponsored Pin --------------------------------------------------------------------
    val points = creative.matchedPoints
    e.int("matchedPointsAtLeast")?.let {
        expect(points.size >= it, "the creative carries at least $it matched point(s) (got ${points.size})")
    }
    e.int("matchedPointsEquals")?.let {
        expect(points.size == it, "the creative carries exactly $it matched point(s) (got ${points.size})")
    }
    if (e.bool("matchedPointsNone") == true) {
        expect(points.isEmpty(), "the creative carries NO matched points (got ${points.size})")
    }
    if (e.bool("matchedPointsNearestFirst") == true) {
        var ordered = true
        for (i in 1 until points.size) if (points[i - 1].distance > points[i].distance) ordered = false
        expect(ordered, "matched points are ordered nearest first")
    }
    if (e.bool("matchedPointsWellFormed") == true) {
        expect(points.isNotEmpty(), "there are matched points to inspect")
        points.forEach { p ->
            expect(p.id.isNotEmpty(), "point id is non-empty")
            expect(
                p.id.startsWith("advertiser_location_"),
                "point id is an Advertiser Location public id (got ${p.id})"
            )
            expect(p.name.isNotEmpty(), "point ${p.id} has a name")
            expect(p.distance >= 0, "point ${p.name} has a non-negative distance")
        }
    }
    if (e.bool("matchedPointsHaveBeacons") == true) {
        expect(points.isNotEmpty(), "there are matched points to inspect")
        val seen = mutableSetOf<String>()
        points.forEach { p ->
            val t = p.tracking
            expect(t != null, "point ${p.name} carries tracking")
            expect(!t?.views.isNullOrEmpty(), "point ${p.name} has a view beacon")
            expect(!t?.taps.isNullOrEmpty(), "point ${p.name} has a tap beacon")
            expect(!t?.clicks.isNullOrEmpty(), "point ${p.name} has a click beacon")
            // A shared beacon would attribute every shop's numbers to whichever one the
            // signed token happens to name.
            t?.views.orEmpty().forEach { item ->
                expect(seen.add(item.url), "point ${p.name} has its own view beacon, not a shared one")
            }
        }
    }
    if (e.bool("matchedPointsHaveClickUrl") == true) {
        points.forEach { p ->
            expect(!p.clickUrl.isNullOrEmpty(), "point ${p.name} carries a resolved destination")
        }
    }

    e.int("clicksAtLeast")?.let {
        val clicks = creative.tracking.clicks.orEmpty()
        expect(clicks.size >= it, "at least $it click URL(s) exposed (got ${clicks.size})")
    }
    e.int("videoEventCount")?.let {
        val events = creative.tracking.videoEvents.orEmpty()
        expect(
            events.size == it,
            "exactly $it video event URL(s) exposed (got ${events.size}: ${events.map { v -> v.key }})"
        )
    }
    (e["videoEventKeys"] as? JsonArray)?.let { keys ->
        val actual = creative.tracking.videoEvents.orEmpty().map { it.key }.toSet()
        val wanted = keys.map { it.jsonPrimitive.content }
        expect(actual.containsAll(wanted), "video events include $wanted (got ${actual.sorted()})")
    }
    if (e.bool("requireVastTagUrl") == true) {
        expect(!creative.getVastTagUrl().isNullOrEmpty(), "a VAST tag URL is exposed")
        expect(creative.isVastTagDelivery(), "isVastTagDelivery() agrees with the delivery mode")
    }
    if (e.bool("requireVastXmlDecodes") == true) {
        val b64 = creative.getVastXmlBase64()
        expect(!b64.isNullOrEmpty(), "vast.xmlBase64 is present")
        val xml = String(java.util.Base64.getDecoder().decode(b64), Charsets.UTF_8)
        expect(xml.contains("<VAST"), "the decoded payload is a VAST document")
        expect(creative.isVastXmlDelivery(), "isVastXmlDelivery() agrees with the delivery mode")
    }
    e.bool("metadataIsSkippable")?.let {
        expect(
            creative.metadata?.isSkippable == it,
            "metadata.isSkippable is $it (got ${creative.metadata?.isSkippable})"
        )
    }
    e.int("skipOffsetSecondsEquals")?.let {
        expect(
            creative.metadata?.skipOffsetSeconds == it,
            "metadata.skipOffsetSeconds is $it (got ${creative.metadata?.skipOffsetSeconds})"
        )
    }
    e.bool("helperIsSkippable")?.let {
        // Proves the helper reads ENGINE metadata rather than falling through to content fields —
        // the Wave 2 fix, which no live scenario exercised until now.
        expect(creative.isSkippable() == it, "isSkippable() is $it (got ${creative.isSkippable()})")
    }
    e.str("helperSkipOffsetEquals")?.let {
        expect(
            creative.getSkipOffset() == it,
            "getSkipOffset() is \"$it\" (got ${creative.getSkipOffset()})"
        )
    }
    e.str("endCardModeEquals")?.let {
        expect(
            creative.metadata?.endCardMode == it,
            "metadata.endCardMode is \"$it\" (got ${creative.metadata?.endCardMode})"
        )
    }
}

// §U wire shape (hand-written: needs the built request, not a served response)
//
// Procedural rather than manifest-driven: these assert what the SDK PUTS ON THE WIRE, which the
// declarative interpreter never inspects. getHttpRequestData builds body and headers without
// sending, so the whole group is offline and deterministic.

internal fun wireShapeGroup(h: Harness, defaultVersion: String) {
    h.scenario("U1", "the canonical request body uses the engine's canonical key names") {
        val request = Admoai.getInstance().createRequestBuilder()
            .addPlacement("home")
            .setUserId("u-1")
            .addGeoTarget(5128581)
            .addLocationTarget(40.7, -74.0)
            .addDestinationTarget(41.0, -73.0, 0.8)
            .build()
        val body = Admoai.getInstance().getHttpRequestData(request).body.orEmpty()

        // `minConfidence` is canonical; `min_confidence` is a back-compat alias the engine keeps
        // only for already-fielded SDKs. A new version must not emit the alias.
        expect(body.contains("\"minConfidence\""), "destination uses the canonical camelCase key")
        expect(!body.contains("min_confidence"), "the legacy snake_case alias is NOT emitted")
        expect(body.contains("\"placements\""), "placements are present")
    }

    h.scenario("U2", "decision headers carry version, language and the SDK User-Agent") {
        val request = Admoai.getInstance().createRequestBuilder().addPlacement("home").build()
        val headers = Admoai.getInstance().getHttpRequestData(request).headers

        expect(
            headers["X-Decision-Version"] == defaultVersion,
            "X-Decision-Version is $defaultVersion (got ${headers["X-Decision-Version"]})"
        )
        expect(
            headers["User-Agent"].orEmpty().startsWith("AdMoaiSDK/"),
            "a User-Agent identifying the SDK is sent (got ${headers["User-Agent"]})"
        )
        expect(
            headers["Content-Type"].orEmpty().startsWith("application/json"),
            "Content-Type is application/json (got ${headers["Content-Type"]})"
        )
    }

    h.scenario("U3", "omitted optional fields are absent from the body, not sent as null") {
        val request = Admoai.getInstance().createRequestBuilder().addPlacement("home").build()
        val body = Admoai.getInstance().getHttpRequestData(request).body.orEmpty()

        // A tolerant engine accepts nulls, but emitting them makes every payload larger and
        // muddies "the publisher did not set this" versus "the publisher cleared this".
        expect(!body.contains("\"format\""), "an unset placement format is omitted entirely")
        expect(!body.contains("\"count\""), "an unset count is omitted entirely")
        expect(!body.contains("null"), "no explicit nulls are emitted anywhere in the body")
    }

    h.scenario("U4", "disabling app and device collection removes those blocks from the wire") {
        val request = Admoai.getInstance().createRequestBuilder()
            .addPlacement("home")
            .disableAppCollection()
            .disableDeviceCollection()
            .build()
        val body = Admoai.getInstance().getHttpRequestData(request).body.orEmpty()

        expect(!body.contains("\"app\""), "the app block is absent")
        expect(!body.contains("\"device\""), "the device block is absent")
    }

    h.scenario("U5", "Journey context reaches the wire as top-level camelCase") {
        val session = freshSession("u5")
        val request = Admoai.getInstance().createRequestBuilder()
            .addPlacement("home")
            .setSessionId(session)
            .setJourneyOpt(JourneyOpt.OPT_IN)
            .build()
        val body = Admoai.getInstance().getHttpRequestData(request).body.orEmpty()

        expect(body.contains("\"sessionId\":\"$session\""), "sessionId is top-level camelCase")
        expect(body.contains("\"journeyOpt\":\"in\""), "journeyOpt serializes to the wire literal \"in\"")
    }
}

// §Y metric-emission scenarios (procedural: they FIRE tracking, not just assert exposure)
//
// Why these exist: every Journey Ad KPI in the Ad Manager is computed by Tinybird pipes from
// emitted tracking rows, and until now the suite emitted almost none of them. It asserted that a
// click URL was *exposed* and never fired it, so no `event='click'` row ever existed — leaving
// BOTH CTR and Journey CTR structurally unverifiable end to end. Scenarios completed in
// milliseconds, so Avg Duration was ~0 and Avg Attention Time (avgDuration x pct) was 0 with it.
//
// These emit the patterns those metrics need. They deliberately assert only what the SDK can
// observe — HTTP 202 from the tracking endpoint. The metric arithmetic is verified separately by
// the Go pipe tests in adhub (tests/decision-engine/tinybird/journey_reporting_pipes_test.go),
// which can read the computed values; an SDK runner cannot.
//
// Y2's pattern is the acceptance case for adhub#2580: one journey clicked three times, another
// not clicked at all. Impression CTR and Journey CTR must diverge from it.

internal fun metricEmissionGroup(h: Harness) {
    h.scenario("Y1", "a fired click is accepted by the engine, so CTR has data to compute from") {
        val sid = freshSession("y1")
        val creative = decideOn(PLACEMENT_PRE_RIDE_A, sid, JourneyOpt.OPT_IN)
            .creativeFor(PLACEMENT_PRE_RIDE_A)
            ?: skip("no journey served on $PLACEMENT_PRE_RIDE_A")

        val impression = creative.tracking.impressions?.firstOrNull()?.url
        expect(impression != null, "a served creative exposes an impression URL")
        expectIngestionAccepted(impression!!)

        val click = creative.tracking.clicks?.firstOrNull()?.url
            ?: skip("this creative exposes no click URL (no destination field configured)")
        // The gap this closes: previously only the URL's presence was asserted, never fired.
        expectClickIngestionAccepted(click)
    }

    h.scenario(
        "Y2",
        "one journey clicked 3x and another not clicked at all — the Journey CTR case (adhub#2580)"
    ) {
        // Journey A: three clicks in ONE instance. Journey CTR must count it ONCE.
        val sidA = freshSession("y2a")
        val a = decideOn(PLACEMENT_PRE_RIDE_A, sidA, JourneyOpt.OPT_IN)
            .creativeFor(PLACEMENT_PRE_RIDE_A)
            ?: skip("no journey served on $PLACEMENT_PRE_RIDE_A")
        val aImpression = a.tracking.impressions?.firstOrNull()?.url
        val aClick = a.tracking.clicks?.firstOrNull()?.url
            ?: skip("this creative exposes no click URL")
        expectIngestionAccepted(aImpression!!)
        repeat(3) { expectClickIngestionAccepted(aClick) }

        // Journey B: impression only, never clicked.
        val sidB = freshSession("y2b")
        val b = decideOn(PLACEMENT_PRE_RIDE_A, sidB, JourneyOpt.OPT_IN)
            .creativeFor(PLACEMENT_PRE_RIDE_A)
            ?: skip("no journey served for the unclicked arm")
        expectIngestionAccepted(b.tracking.impressions!!.first().url)

        // The SDK cannot read the computed metric, so the claim here is only that the pattern was
        // emitted. Expected downstream, over this window:
        //   impression CTR = 3 clicks / 2 impressions  (clicks are not capped per journey)
        //   Journey CTR    = 1 clicked journey / 2 started  = 50%
        // Those must differ. They do not today — that is adhub#2580.
        expect(
            a.journeyInstanceId() != b.journeyInstanceId(),
            "the two arms are separate journey instances, so per-journey reach is measurable"
        )
    }

    h.scenario(
        "Y3",
        "a completed journey spans real wall-clock, so Avg Duration and Avg Attention Time are non-zero"
    ) {
        requireFixture(PLACEMENT_CPT_FINAL_EARLY, "adhub#2362")
        val sid = freshSession("y3")

        val early = decideOn(PLACEMENT_CPT_FINAL_EARLY, sid, JourneyOpt.OPT_IN)
            .creativeFor(PLACEMENT_CPT_FINAL_EARLY)
            ?: skip("no journey served on $PLACEMENT_CPT_FINAL_EARLY")
        expectIngestionAccepted(early.tracking.impressions!!.first().url)

        // Avg Duration is measured completion_ts - first_event_ts. Every other scenario completes
        // in milliseconds, so the metric floored at ~0 and "0 because fast" was indistinguishable
        // from "0 because broken". This gap makes the value assertable downstream.
        Thread.sleep(3_000)

        val complete = decideOn(PLACEMENT_CPT_FINAL_COMPLETE, sid, JourneyOpt.OPT_IN)
            .creativeFor(PLACEMENT_CPT_FINAL_COMPLETE)
            ?: skip("final stage did not serve")
        expect(
            complete.isJourneyCompletion(),
            "the final stage of a final_stage deal flips isCompletion, which is what closes the instance"
        )
        expectIngestionAccepted(complete.tracking.impressions!!.first().url)

        // Downstream, over this window: avg_duration_seconds >= 3, and Avg Attention Time =
        // avg_duration x 30/100 (the pct now seeded on e2e_cpt_final_journey).
    }
}
