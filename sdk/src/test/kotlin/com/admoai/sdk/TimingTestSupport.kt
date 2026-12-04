package com.admoai.sdk

private val TIMING_KEYS = setOf("sdk_decision_latency_ms", "sdk_decision_request_id", "sdk_form_load_latency_ms")

/**
 * [url] without the three timing values the SDK adds to first-party beacons, and with every other
 * character as it was, except that empty query segments (a trailing or doubled `&`) are dropped.
 * Only for IDENTIFYING which served beacon a recorded URL is (labels, lookups): it hides lost or
 * added characters, so a byte-for-byte claim uses [isServedPlusPair] instead.
 */
internal fun withoutTimingValues(url: String): String {
    val fragmentStart = url.indexOf('#').let { if (it < 0) url.length else it }
    val beforeFragment = url.substring(0, fragmentStart)
    val fragment = url.substring(fragmentStart)
    val queryStart = beforeFragment.indexOf('?')
    if (queryStart < 0) return url
    val kept = beforeFragment.substring(queryStart + 1).split('&').filter {
        it.isNotEmpty() &&
            it.substringBefore('=') !in TIMING_KEYS
    }
    val path = beforeFragment.substring(0, queryStart)
    return (if (kept.isEmpty()) path else path + "?" + kept.joinToString("&")) + fragment
}

private const val LATENCY_NAME = "sdk_decision_latency_ms"
private const val REQUEST_ID_NAME = "sdk_decision_request_id"
private val PAIR_AT_END = Regex("[?&]$LATENCY_NAME=([^&#]*)&$REQUEST_ID_NAME=([^&#]*)$")

/** The (latency, request id) a recorded URL ends its query with (before any `#fragment`), or null when it has none. */
internal fun pairOf(recorded: String): Pair<String, String>? {
    val beforeFragment = recorded.substringBefore('#')
    val match = PAIR_AT_END.find(beforeFragment) ?: return null
    return match.groupValues[1] to match.groupValues[2]
}

private fun holdsTimingKey(url: String): Boolean {
    val beforeFragment = url.substringBefore('#')
    val queryStart = beforeFragment.indexOf('?')
    if (queryStart < 0) return false
    return beforeFragment.substring(queryStart + 1).split('&').any { pair ->
        if (pair.isEmpty()) return@any false
        val rawName = pair.substringBefore('=')
        val name = try {
            java.net.URLDecoder.decode(rawName, "UTF-8")
        } catch (_: IllegalArgumentException) {
            rawName
        }
        name in TIMING_KEYS
    }
}

/**
 * The exact URL the SDK sends for [served] when the answer measured [latency] ms and [id]: a test-side
 * re-implementation of the append rule (never the SDK's own appender, which would be circular).
 * A served URL that already holds a timing key is sent unchanged.
 */
internal fun expectedSend(served: String, latency: String, id: String): String {
    if (holdsTimingKey(served)) return served
    val fragmentStart = served.indexOf('#').let { if (it < 0) served.length else it }
    val beforeFragment = served.substring(0, fragmentStart)
    val fragment = served.substring(fragmentStart)
    val queryStart = beforeFragment.indexOf('?')
    val separator = when {
        queryStart < 0 -> "?"
        queryStart == beforeFragment.length - 1 || beforeFragment.endsWith("&") -> ""
        else -> "&"
    }
    return beforeFragment + separator + "$LATENCY_NAME=$latency&$REQUEST_ID_NAME=$id" + fragment
}

/** A latency the SDK can send: whole milliseconds, no sign, no leading zero. */
internal val LATENCY_VALUE = Regex("^(0|[1-9][0-9]*)$")

/** A request id the SDK can send: a lowercase hyphenated UUID v4. */
internal val REQUEST_ID_VALUE = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

/**
 * True when [recorded] is [served] plus exactly a pair the SDK can send, byte for byte (or [served]
 * itself when it held a timing key).
 */
internal fun isServedPlusPair(recorded: String, served: String): Boolean {
    if (holdsTimingKey(served)) return recorded == served
    val (latency, id) = pairOf(recorded) ?: return false
    if (!LATENCY_VALUE.matches(latency) || !REQUEST_ID_VALUE.matches(id)) return false
    return recorded == expectedSend(served, latency, id)
}

/**
 * One message per [recorded] URL that is not the exact append of a distinct [served] URL; each served
 * URL is used once, so [recorded] is compared with [served] as a multiset.
 */
internal fun servedPlusPairMismatches(recorded: List<String>, served: List<String>): List<String> {
    val unmatched = served.toMutableList()
    val problems = mutableListOf<String>()
    for (url in recorded) {
        val hit = unmatched.indexOfFirst { isServedPlusPair(url, it) }
        if (hit >= 0) unmatched.removeAt(hit) else problems += "$url is not any served URL plus exactly its pair"
    }
    unmatched.forEach { problems += "$it was served but nothing was sent for it" }
    return problems
}
