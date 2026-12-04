package com.admoai.sdk

private val TIMING_KEYS = setOf("sdk_decision_latency_ms", "sdk_decision_request_id", "sdk_form_load_latency_ms")

/**
 * [url] without the three timing values the SDK adds to first-party beacons, and with every other
 * character as it was, except that empty query segments (a trailing or doubled `&`) are dropped.
 * Apply it to BOTH sides of a comparison: a served `?e=abc&` and the beacon sent for it compare equal. Lets the shared scenarios compare beacons on what the engine served.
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
