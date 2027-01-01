package com.admoai.sdk

import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.SlideChange
import com.admoai.sdk.model.response.slides
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject

/**
 * The creative expectations the shared manifest (`@admoai/sdk-scenarios`) states ONCE and both of
 * its interpreters check: `fixtureScenarios` (offline, [FixtureScenariosTest]) and the live
 * `scenarios` (against an engine, `ManifestRunner`). Same key, same semantics, one implementation,
 * so the offline and the live claim cannot drift apart.
 *
 * Every function throws [AssertionError] (never returns) when the creative disagrees.
 */
internal fun expectationFailure(message: String): Nothing = throw AssertionError(message)

internal fun expectedStrings(value: JsonElement?): List<String> =
    (value as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull } ?: emptyList()

/** `templateKey`: the served `template.key`. */
internal fun checkTemplateKey(label: String, expected: JsonElement?, creative: Creative) {
    val want = (expected as? JsonPrimitive)?.takeIf { it.isString }?.content
    if (want != creative.template?.key) {
        expectationFailure("$label: templateKey expected $want, got ${creative.template?.key}")
    }
}

/** `contentKeys`: the exact SET of plain content keys; slides and matched points are not plain contents. */
internal fun checkContentKeys(label: String, expected: JsonElement?, creative: Creative) {
    val plain = creative.contents.map { it.key }.toSet() - setOf("slides", "matched_points")
    val want = expectedStrings(expected).toSet()
    if (want != plain) expectationFailure("$label: contentKeys expected ${want.sorted()}, got ${plain.sorted()}")
}

/** `styleIn`: a non-empty list the served `template.style` belongs to. */
internal fun checkStyleIn(label: String, expected: JsonElement?, creative: Creative) {
    val allowed = expectedStrings(expected)
    if (allowed.isEmpty()) expectationFailure("$label: styleIn must be a non-empty list of strings")
    val style = creative.template?.style
    if (style == null || style !in allowed) expectationFailure("$label: template.style $style is not one of $allowed")
}

/** `journeyStageKey`: the served creative's `journey.stageKey`. */
internal fun checkJourneyStageKey(label: String, expected: JsonElement?, creative: Creative) {
    val want = (expected as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: expectationFailure("$label: journeyStageKey must be a string")
    if (creative.journey?.stageKey != want) {
        expectationFailure("$label: journey.stageKey expected $want, got ${creative.journey?.stageKey}")
    }
}

/**
 * `metadata`: each listed key must equal the served value; JSON `null` means the key is absent.
 */
internal fun checkMetadata(label: String, expected: JsonElement?, creative: Creative) {
    val metadata = creative.metadata
    val wanted = expected as? JsonObject ?: expectationFailure("$label: metadata expectation is not an object")
    for ((key, value) in wanted) {
        when (key) {
            "effectiveStandardFormatKey" -> expectOptional(label, key, metadata?.effectiveStandardFormatKey, value)

            "effectiveStandardFormatVersion" ->
                expectOptional(label, key, metadata?.effectiveStandardFormatVersion, value)

            "templateSource" -> expectOptional(label, key, metadata?.templateSource, value)

            "assetContext" -> expectOptional(label, key, metadata?.assetContext, value)

            "language" -> expectOptional(label, key, metadata?.language, value)

            else -> expectationFailure(
                "$label: unknown metadata expect key $key (known: effectiveStandardFormatKey, " +
                    "effectiveStandardFormatVersion, templateSource, assetContext, language)"
            )
        }
    }
}

/** JSON null expects the property to be `null`; anything else must equal it, type included. */
private fun expectOptional(label: String, key: String, actual: Any?, expected: JsonElement) {
    val primitive = expected as? JsonPrimitive
    when {
        expected is JsonNull ->
            if (actual != null) expectationFailure("$label: metadata.$key is absent, got $actual")

        primitive == null -> expectationFailure("$label: metadata.$key expectation $expected has the wrong type")

        // The JSON type is part of the expectation: "1" never matches 1, nor 1 "1".
        actual is String ->
            if (!primitive.isString || primitive.content != actual) {
                expectationFailure("$label: metadata.$key expected ${primitive.contentOrNull}, got $actual")
            }

        actual is Int ->
            if (primitive.isString || primitive.intOrNull != actual) {
                expectationFailure("$label: metadata.$key expected ${primitive.intOrNull}, got $actual")
            }

        else -> expectationFailure("$label: metadata.$key is $actual, expected $expected")
    }
}

/** `clickKeys`: the exact set of creative-level click tracker keys (order not asserted, duplicates are). */
internal fun checkClickKeys(label: String, expected: JsonElement?, creative: Creative) {
    val want = expectedStrings(expected).sorted()
    val got = creative.tracking.clicks.orEmpty().map { it.key }.sorted()
    if (want != got) expectationFailure("$label: clickKeys expected $want, got $got")
}

private val SLIDE_EXPECT_KEYS = setOf("slideId", "position", "contentKeys", "viewKeys", "clickKeys")

/**
 * `slides`: the ordered, exact list of the served creative's slides, read through the public slide
 * API. Each element states `slideId`, `position` and the exact sets `contentKeys`, `viewKeys`,
 * `clickKeys`.
 */
internal fun checkSlides(label: String, expected: JsonElement?, creative: Creative) {
    val wanted = expected as? JsonArray ?: expectationFailure("$label: slides expectation is not an array")
    val slides = creative.slides
    if (wanted.size !=
        slides.size
    ) {
        expectationFailure("$label: slide count expected ${wanted.size}, got ${slides.size}")
    }
    wanted.forEachIndexed { index, element ->
        val want = element.jsonObject
        val slide = slides[index]
        val at = "$label: slide ${index + 1}"
        want.keys.filterNot {
            it in SLIDE_EXPECT_KEYS
        }.forEach { expectationFailure("$at: unknown slide expect key $it") }
        val wantId = (want["slideId"] as? JsonPrimitive)?.contentOrNull
        if (wantId != slide.slideId) expectationFailure("$at slideId expected $wantId, got ${slide.slideId}")
        val wantPosition = (want["position"] as? JsonPrimitive)?.intOrNull
        if (wantPosition !=
            slide.position
        ) {
            expectationFailure("$at position expected $wantPosition, got ${slide.position}")
        }
        sameSet("$at contentKeys", want["contentKeys"], slide.contents.map { it.key })
        sameSet("$at viewKeys", want["viewKeys"], slide.tracking?.views.orEmpty().map { it.key })
        sameSet("$at clickKeys", want["clickKeys"], slide.tracking?.clicks.orEmpty().map { it.key })
    }
}

private fun sameSet(what: String, expected: JsonElement?, served: List<String>) {
    val want = expectedStrings(expected).toSet()
    if (want != served.toSet()) expectationFailure("$what expected ${want.sorted()}, got ${served.toSet().sorted()}")
}

/**
 * The URL a manifest `slideTracking` beacon (`{slide, view}`, `{slide, click}`, `{click}`,
 * `{custom}`) names on [creative], or null when the creative has no such tracker.
 */
internal fun resolveBeacon(beacon: JsonObject, creative: Creative): String? {
    fun key(name: String) = (beacon[name] as? JsonPrimitive)?.takeIf { it.isString }?.content
    (beacon["slide"] as? JsonPrimitive)?.let { slideN ->
        val slide = creative.slides.getOrNull((slideN.intOrNull ?: return null) - 1) ?: return null
        key("view")?.let { k -> return slide.tracking?.views?.firstOrNull { it.key == k }?.url }
        key("click")?.let { k -> return slide.tracking?.clicks?.firstOrNull { it.key == k }?.url }
        return null
    }
    key("click")?.let { k -> return creative.tracking.clicks?.firstOrNull { it.key == k }?.url }
    key("custom")?.let { k -> return creative.tracking.custom?.firstOrNull { it.key == k }?.url }
    return null
}

/**
 * The inverse of [resolveBeacon] for the slide trackers: which `{slide, view|click}` a dispatched
 * URL is, matched against the creative's own slide tracker URLs, or null when it is none of them.
 */
internal fun describeBeacon(url: String, creative: Creative): String? {
    val served = withoutTimingValues(url)
    creative.slides.forEachIndexed { index, slide ->
        slide.tracking?.views.orEmpty().firstOrNull {
            withoutTimingValues(it.url) == served
        }?.let { return "{slide ${index + 1}, view ${it.key}}" }
        slide.tracking?.clicks.orEmpty().firstOrNull {
            withoutTimingValues(it.url) == served
        }?.let { return "{slide ${index + 1}, click ${it.key}}" }
    }
    creative.tracking.clicks.orEmpty().firstOrNull {
        withoutTimingValues(it.url) == served
    }?.let { return "{click ${it.key}}" }
    creative.tracking.custom.orEmpty().firstOrNull {
        withoutTimingValues(it.url) == served
    }?.let { return "{custom ${it.key}}" }
    return null
}

/** Every tracker URL the creative itself serves (slides included), as served. */
internal fun servedBeaconUrls(creative: Creative): List<String> = creative.slides.flatMap { slide ->
    slide.tracking?.views.orEmpty().map { it.url } + slide.tracking?.clicks.orEmpty().map { it.url }
} + creative.tracking.clicks.orEmpty().map { it.url } + creative.tracking.custom.orEmpty().map { it.url }

/** Each dispatched URL is a served URL of [creative] plus exactly the pair, byte for byte. */
internal fun checkDispatchedExactAppend(label: String, creative: Creative, dispatched: List<String>) {
    val served = servedBeaconUrls(creative)
    val bad = dispatched.filter { url -> served.none { isServedPlusPair(url, it) } }
    if (bad.isNotEmpty()) expectationFailure("$label: beacons that are not a served URL plus exactly its pair: $bad")
}

internal fun describeExpected(beacon: JsonObject): String {
    val slide = (beacon["slide"] as? JsonPrimitive)?.content
    val view = (beacon["view"] as? JsonPrimitive)?.contentOrNull
    val click = (beacon["click"] as? JsonPrimitive)?.contentOrNull
    val custom = (beacon["custom"] as? JsonPrimitive)?.contentOrNull
    return when {
        slide != null && view != null -> "{slide $slide, view $view}"
        slide != null && click != null -> "{slide $slide, click $click}"
        click != null -> "{click $click}"
        custom != null -> "{custom $custom}"
        else -> beacon.toString()
    }
}

/**
 * A live `slideTracking`'s `expect.beacons`: the first-party beacons the SDK dispatched, in
 * dispatch order, are exactly the expected list. Each dispatched URL is mapped back to the
 * tracker of [creative] it is, so a failure names slides and keys, not opaque URLs.
 */
internal fun checkDispatchedBeacons(
    label: String,
    expected: JsonElement?,
    creative: Creative,
    dispatched: List<String>
) {
    val wanted = (expected as? JsonArray ?: JsonArray(emptyList())).map { describeExpected(it.jsonObject) }
    val got = dispatched.map { describeBeacon(it, creative) ?: "an unknown beacon $it" }
    if (wanted != got) expectationFailure("$label: beacons, in dispatch order, expected $wanted, got $got")
}

/**
 * `engineAcceptsEveryBeacon`: the engine answered every tracking GET that was sent, and every
 * answer is below 400 (a click's 302 is an acceptance). Shared by `pinTracking` and `slideTracking`.
 */
internal fun checkEngineAcceptedEveryBeacon(sentCount: Int, answers: List<Pair<String, Int>>) {
    if (answers.size != sentCount) expectationFailure("the engine answered every beacon (${answers.size}/$sentCount)")
    val rejected = answers.filter { it.second !in 200..399 }
    if (rejected.isNotEmpty()) {
        expectationFailure(
            "the engine accepts every beacon (rejected: ${rejected.map {
                it.second
            }})"
        )
    }
}

/** One validated step of a live `slideTracking`: the single action the runner replays. */
internal sealed interface SlideStep {
    /** `slideView: n` -> `trackSlideView` on the 1-based slide [position]. */
    data class SlideView(val position: Int) : SlideStep

    /** `slideClick: n` -> `trackSlideClick` on the 1-based slide [position]. */
    data class SlideClick(val position: Int) : SlideStep

    /**
     * `slideChange: {slide: n, change: "user"|"automatic"}` -> `trackSlideChange` on the 1-based
     * slide [position] (schemaVersion 12).
     */
    data class Change(val position: Int, val change: SlideChange) : SlideStep

    /** `fireClick: null` -> the default creative click; `fireClick: "key"` -> that click key. */
    data class FireClick(val key: String?) : SlideStep
}

/**
 * Reads one `slideTracking` step, refusing anything malformed with an [expectationFailure] that
 * shows the step: it must name exactly one action, a slide position must be a positive whole
 * number, and `fireClick` must be JSON null or a string (a number or object is not a click key).
 */
internal fun parseSlideStep(id: String, step: JsonObject): SlideStep {
    if (step.size != 1) expectationFailure("$id: slideTracking step $step must name exactly one action")
    fun position(key: String): Int {
        val value = step.getValue(key) as? JsonPrimitive
        val n = value?.takeIf { !it.isString }?.intOrNull
        if (n == null || n < 1) {
            expectationFailure("$id: slideTracking step $step: $key must be a positive whole number")
        }
        return n
    }
    return when {
        step.containsKey("slideView") -> SlideStep.SlideView(position("slideView"))

        step.containsKey("slideClick") -> SlideStep.SlideClick(position("slideClick"))

        step.containsKey("slideChange") -> parseSlideChange(id, step)

        step.containsKey("fireClick") -> when (val v = step.getValue("fireClick")) {
            is JsonNull -> SlideStep.FireClick(null)

            is JsonPrimitive ->
                if (v.isString) SlideStep.FireClick(v.content) else fireClickRefused(id, step)

            else -> fireClickRefused(id, step)
        }

        else -> expectationFailure("$id: slideTracking step $step names no known action")
    }
}

/** The keys of a `slideChange` step (schemaVersion 12): `{"slide": 2, "change": "user"}`. */
internal val SLIDE_CHANGE_KEYS = setOf("slide", "change")

/**
 * Reads a `slideChange` step: `{"slide": <1-based whole number>, "change": "user" | "automatic"}`.
 * Any other `change`, a missing, non-int or zero `slide`, an extra key, or a value that is not an
 * object is refused with an [expectationFailure] showing the step: a refusal to judge, never a guess.
 */
private fun parseSlideChange(id: String, step: JsonObject): SlideStep {
    fun refuse(why: String): Nothing = expectationFailure("$id: slideTracking step $step: slideChange $why")
    val body = step.getValue("slideChange") as? JsonObject ?: refuse("must be an object {slide, change}")
    body.keys.filter { it !in SLIDE_CHANGE_KEYS }.sorted().firstOrNull()?.let {
        refuse("names unknown key $it (known: ${SLIDE_CHANGE_KEYS.sorted()})")
    }
    val slide = (body["slide"] as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
    if (slide == null || slide < 1) refuse("slide must be a positive whole number")
    val change = (body["change"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    return when (change) {
        "user" -> SlideStep.Change(slide, SlideChange.USER)
        "automatic" -> SlideStep.Change(slide, SlideChange.AUTOMATIC)
        else -> refuse("change must be \"user\" or \"automatic\"")
    }
}

/** The `view` key a `slideChange` of [change] sends: `slide_swipe` (user) or `slide_auto_swipe`. */
internal fun swipeKey(change: SlideChange): String =
    if (change == SlideChange.USER) "slide_swipe" else "slide_auto_swipe"

/**
 * The beacons ([dispatchedForStep], as descriptions from [describeBeacon]) one `slideChange` step may
 * own: at most the view of its slide, then at most one swipe view of it whose key matches the change.
 * Anything else dispatched during the step (another slide, the other kind of swipe, a click, a
 * duplicate) is a failure, so a wrong-kind swipe is never absorbed by a neighbouring step.
 */
internal fun checkSlideChangeStepBeacons(id: String, step: SlideStep.Change, dispatchedForStep: List<String>) {
    val view = "{slide ${step.position}, view slide_view}"
    val swipe = "{slide ${step.position}, view ${swipeKey(step.change)}}"
    val allowed = listOf(listOf(), listOf(view), listOf(swipe), listOf(view, swipe))
    if (dispatchedForStep !in allowed) {
        expectationFailure(
            "$id: a slideChange to slide ${step.position} (${step.change}) owns at most $view then $swipe, " +
                "got $dispatchedForStep"
        )
    }
}

private fun fireClickRefused(id: String, step: JsonObject): Nothing =
    expectationFailure("$id: slideTracking step $step: fireClick must be null or a click key string")

/**
 * What the app fired for one decision response, for `latencyPair`: [served] is every first-party
 * beacon URL the creative served for the beacons the scenario fires, and [recorded] is the
 * `/v1/tracking` URLs the SDK put on the wire for that response.
 */
internal data class LatencyResponse(val served: List<String>, val recorded: List<String>)

/**
 * Every `latencyPair.expect` value that is present must be a JSON boolean (`true` or `false`);
 * a string such as `"true"` is refused, so a claim is never silently skipped.
 */
internal fun requireBooleanExpectations(id: String, expect: JsonObject) {
    for ((key, value) in expect) {
        val ok = value is JsonPrimitive && !value.isString && value.booleanOrNull != null
        if (!ok) expectationFailure("$id: latencyPair.expect.$key must be a boolean (true or false), got $value")
    }
}

private val LATENCY_KEY = "sdk_decision_latency_ms"
private val REQUEST_ID_KEY = "sdk_decision_request_id"

/**
 * `latencyPair` (schemaVersion 9). Pure: returns one message per failed claim, empty when all hold.
 * `everyBeaconCarriesPair`: each recorded URL ends its query with the two keys, each exactly once, a decimal
 * integer latency and a lowercase UUID v4, and is a served URL plus exactly that pair, byte for byte (see [expectedSend]).
 * `samePairWithinResponse`: one (latency, id) per response. `distinctIdAcrossResponses`: the ids of
 * different responses differ.
 */
internal fun checkLatencyPair(
    responses: List<LatencyResponse>,
    everyBeaconCarriesPair: Boolean,
    samePairWithinResponse: Boolean,
    distinctIdAcrossResponses: Boolean
): List<String> {
    val failures = mutableListOf<String>()
    val pairsPerResponse = responses.map { mutableListOf<Pair<String, String>>() }
    responses.forEachIndexed { r, response ->
        val label = "response ${r + 1}"
        if (response.recorded.size != response.served.size) {
            failures += "$label: ${response.served.size} beacon(s) fired but ${response.recorded.size} reached the wire"
        }
        // As a multiset, whatever the value of everyBeaconCarriesPair: [impression, click] is not [imp, imp].
        val pair = response.recorded.firstNotNullOfOrNull(::pairOf)
        val wanted = if (everyBeaconCarriesPair && pair != null) {
            response.served.map { expectedSend(it, pair.first, pair.second) }
        } else {
            response.served
        }
        val unmatched = wanted.toMutableList()
        val extra = mutableListOf<String>()
        for (url in response.recorded) {
            val hit = unmatched.indexOfFirst {
                it == url || (!everyBeaconCarriesPair && isServedPlusPair(url, it))
            }
            if (hit >= 0) unmatched.removeAt(hit) else extra += url
        }
        if (extra.isNotEmpty() || unmatched.isNotEmpty()) {
            failures += "$label: the beacons on the wire are ${response.recorded}, " +
                "not the $wanted the creative served plus its pair (not the exact append)"
        }
        for (url in response.recorded) {
            val match = pairOf(url)
            if (match == null) {
                if (everyBeaconCarriesPair) {
                    failures +=
                        "$label: $url does not end with $LATENCY_KEY and $REQUEST_ID_KEY"
                }
                continue
            }
            val (latency, id) = match
            pairsPerResponse[r] += latency to id
            if (!everyBeaconCarriesPair) continue
            val keys = url.substringAfter('?', "").substringBefore('#').split('&').map { it.substringBefore('=') }
            for (key in listOf(LATENCY_KEY, REQUEST_ID_KEY)) {
                val times = keys.count { it == key }
                if (times != 1) failures += "$label: $key appears $times times in $url"
            }
            if (!LATENCY_VALUE.matches(latency)) {
                failures +=
                    "$label: latency \"$latency\" is not a decimal integer >= 0 in $url"
            }
            if (!REQUEST_ID_VALUE.matches(id)) failures += "$label: id \"$id\" is not a lowercase UUID v4 in $url"
            if (response.served.none { isServedPlusPair(url, it) }) {
                failures += "$label: $url is not any served URL plus exactly the pair, which the creative never served"
            }
        }
    }
    if (samePairWithinResponse) {
        pairsPerResponse.forEachIndexed { r, pairs ->
            if (pairs.toSet().size >
                1
            ) {
                failures += "response ${r + 1}: its beacons carry different pairs ${pairs.toSet()}"
            }
        }
    }
    if (distinctIdAcrossResponses) {
        val ids = pairsPerResponse.map { pairs -> pairs.map { it.second }.toSet() }
        for (i in ids.indices) {
            for (j in i + 1 until ids.size) {
                if (ids[i].intersect(ids[j]).isNotEmpty()) {
                    failures += "responses ${i + 1} and ${j + 1} carry the same request id ${ids[i].intersect(ids[j])}"
                }
            }
        }
    }
    return failures
}
