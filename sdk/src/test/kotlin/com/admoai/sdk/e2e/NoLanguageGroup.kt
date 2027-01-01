package com.admoai.sdk.e2e

import com.admoai.sdk.Admoai
import com.admoai.sdk.config.SDKConfig
import com.admoai.sdk.exception.AdMoaiNetworkException
import com.admoai.sdk.exception.AdMoaiValidationException
import com.admoai.sdk.model.common.Error
import com.admoai.sdk.model.common.JourneyOpt
import com.admoai.sdk.model.response.DecisionResponse
import com.admoai.sdk.utils.isJourneyAd
import com.admoai.sdk.utils.journeyDefinitionKey
import io.ktor.client.engine.cio.CIO
import kotlinx.coroutines.runBlocking

// The Journey behind the shared scenarios JL1 and JL3 (adhub#9937, adhub#9941): one Card screen written in
// Spanish and English, whose Journey Ad lists Spanish then English, Spanish its default.
private const val PLACEMENT_LANGUAGE = "sdk_journey_language"
private const val LANGUAGE_DEF = "sdk_journey_language_journey"
private const val LANGUAGE_DEFAULT = "es"

// The engine's answer when the placement is not in its database: an error (HTTP 422), code 10017. The
// same code 10017 is also the engine's "No ads found for placement" WARNING on a served 200, so the skip
// below is told apart by error vs warning and by the message, never by the code alone.
private const val PLACEMENT_NOT_FOUND = 10017

/**
 * §N An app that sets no language (adhub#10042).
 *
 * The shared scenarios cannot say "send no language": the iOS SDK cannot send a request without one
 * (URLSession adds the system's Accept-Language), so the case lives here, in the Android and Flutter
 * hand-written suites. With `defaultLanguage` unset, this SDK sends no Accept-Language, so the engine
 * serves the Journey Ad's default language: Spanish on this placement, not English, the first by its code.
 *
 * SKIP only when the engine answers with exactly one error, code 10017, saying this placement key "was not
 * found": an engine older than adhub#9941's seed. Every other answer that is not Spanish is a FAIL that
 * prints what was sent and what came back.
 */
internal fun noLanguageGroup(h: Harness, baseUrl: String, version: String) {
    println("§N An app that sets no language")

    h.scenario("N1", "an app that sets no language is served the Journey Ad's default language", "adhub#10042") {
        val session = freshSession("n1")
        val language: String? = null
        val sent = "POST /v1/decision placement=$PLACEMENT_LANGUAGE session=$session journeyOpt=in " +
            "X-Decision-Version=$version defaultLanguage=${language ?: "<unset> (no Accept-Language)"}"
        configureLanguage(baseUrl, version, language)
        try {
            val response = try {
                decideOn(PLACEMENT_LANGUAGE, session, JourneyOpt.OPT_IN)
            } catch (e: AdMoaiValidationException) {
                skipIfPlacementNotSeeded(e.errors)
                throw AssertionError(
                    "the engine refused the request. Sent: $sent. Answer: HTTP 422 ${describe(e.errors)}"
                )
            } catch (e: AdMoaiNetworkException) {
                throw AssertionError(
                    "the engine refused the request. Sent: $sent. " +
                        "Answer: HTTP ${e.statusCode ?: "<none>"} ${describe(e.errors)} (${e.message})"
                )
            }
            val creative = response.creativeFor(PLACEMENT_LANGUAGE)
            val served = "Answer: definitionKey=${creative?.journeyDefinitionKey() ?: "<none>"} " +
                "metadata.language=${creative?.metadata?.language ?: "<none>"} ${describeWarnings(response)}"
            expect(
                creative != null && creative.isJourneyAd() && creative.journeyDefinitionKey() == LANGUAGE_DEF,
                "the Journey $LANGUAGE_DEF serves on $PLACEMENT_LANGUAGE. Sent: $sent. $served"
            )
            expect(
                creative!!.metadata?.language == LANGUAGE_DEFAULT,
                "metadata.language is the Journey Ad's default $LANGUAGE_DEFAULT. Sent: $sent. $served"
            )
        } finally {
            configureLanguage(baseUrl, version, "en")
        }
    }
}

/** Skips only on exactly one error, code 10017, naming this placement key as not found. */
private fun skipIfPlacementNotSeeded(errors: List<Error>) {
    val only = errors.singleOrNull() ?: return
    if (only.code == PLACEMENT_NOT_FOUND && only.message == "The placement key `$PLACEMENT_LANGUAGE` was not found") {
        skip(
            "this engine has no placement '$PLACEMENT_LANGUAGE' (HTTP 422, error 10017 \"${only.message}\"): " +
                "it predates the adhub#9941 seed"
        )
    }
}

private fun describe(errors: List<Error>): String =
    if (errors.isEmpty()) "errors=<none>" else "errors=" + errors.joinToString { "[${it.code}] ${it.message}" }

private fun describeWarnings(response: DecisionResponse): String =
    "warnings=" + (response.warnings?.joinToString { "[${it.code}] ${it.message}" } ?: "<none>")

private fun configureLanguage(baseUrl: String, version: String, language: String?) {
    runBlocking {
        Admoai.getInstance().configure(
            SDKConfig(
                baseUrl = baseUrl,
                apiVersion = version,
                enableLogging = false,
                defaultLanguage = language,
                networkClientEngine = CIO.create()
            )
        )
    }
    Admoai.getInstance().logSink = { _, _, _ -> }
}
