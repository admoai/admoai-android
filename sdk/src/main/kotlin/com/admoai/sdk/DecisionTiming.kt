package com.admoai.sdk

import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.DecisionResponse
import com.admoai.sdk.model.response.InteractiveExperience
import com.admoai.sdk.model.response.TrackingDetail
import com.admoai.sdk.model.response.matchedPoints
import com.admoai.sdk.model.response.slides
import java.net.URLDecoder
import java.util.UUID

/**
 * How long one decision request took on the network, as the SDK measured it, and the random id the
 * SDK gave that answer. Created once per answer that decoded successfully and never changed
 * afterwards: every first-party tracking event of that answer carries the same pair.
 *
 * Internal on purpose: the app never reads it, and it is never logged at any level, so [toString]
 * hides the values too.
 */
internal data class DecisionTiming(val latencyMs: Long, val requestId: String) {

    /**
     * [url] with the pair (and [formLoadMs], when given) appended after its own query, before any
     * `#fragment`. Plain string concatenation: the original characters, the opaque token `e`
     * included, stay byte-identical. A URL that already names any of the SDK's values (plain or
     * percent-encoded) is returned unchanged.
     */
    fun appendedTo(url: String, formLoadMs: Long? = null): String {
        val fragmentStart = url.indexOf('#').let { if (it < 0) url.length else it }
        val beforeFragment = url.substring(0, fragmentStart)
        val fragment = url.substring(fragmentStart)
        val queryStart = beforeFragment.indexOf('?')
        if (queryStart >= 0 && namesTimingValue(beforeFragment.substring(queryStart + 1))) return url
        val added = buildString {
            append(LATENCY_PARAMETER).append('=').append(latencyMs)
            append('&').append(REQUEST_ID_PARAMETER).append('=').append(requestId)
            if (formLoadMs != null) {
                append('&').append(FORM_LOAD_PARAMETER).append('=').append(maxOf(formLoadMs, 0L))
            }
        }
        // The query starts at the first `?`; a later `?` is just a character inside it.
        val separator = when {
            queryStart < 0 -> "?"
            queryStart == beforeFragment.length - 1 || beforeFragment.endsWith("&") -> ""
            else -> "&"
        }
        return beforeFragment + separator + added + fragment
    }

    override fun toString(): String = "DecisionTiming(<redacted>)"

    companion object {
        const val LATENCY_PARAMETER = "sdk_decision_latency_ms"
        const val REQUEST_ID_PARAMETER = "sdk_decision_request_id"
        const val FORM_LOAD_PARAMETER = "sdk_form_load_latency_ms"

        private val NAMES = setOf(LATENCY_PARAMETER, REQUEST_ID_PARAMETER, FORM_LOAD_PARAMETER)

        /** The pair for a request handed over at [startNs] whose body was complete at [endNs]. */
        fun measured(startNs: Long, endNs: Long, requestId: String = newRequestId()): DecisionTiming =
            DecisionTiming(wholeMilliseconds(startNs, endNs), requestId)

        /** Whole milliseconds between two monotonic readings, rounded down; 0 when [endNs] is not after [startNs]. */
        fun wholeMilliseconds(startNs: Long, endNs: Long): Long = if (endNs >
            startNs
        ) {
            (endNs - startNs) / 1_000_000L
        } else {
            0L
        }

        /** A lowercase, hyphenated UUID v4 (the engine accepts that form only). */
        fun newRequestId(): String = UUID.randomUUID().toString()

        private fun namesTimingValue(query: String): Boolean = query.split('&').any { pair ->
            if (pair.isEmpty()) return@any false
            val rawName = pair.substringBefore('=')
            val name = try {
                URLDecoder.decode(rawName, "UTF-8")
            } catch (_: IllegalArgumentException) {
                rawName
            }
            name in NAMES
        }
    }
}

/**
 * The monotonic clock the decision timing is read from, in nanoseconds: `SystemClock.elapsedRealtimeNanos`
 * (keeps counting in deep sleep), or `System.nanoTime` where Android's clock is unavailable (JVM unit tests).
 */
internal fun monotonicNanos(): Long = try {
    android.os.SystemClock.elapsedRealtimeNanos()
} catch (_: Throwable) {
    System.nanoTime()
}

/**
 * The SDK's in-memory memory of recent answers, so that a URL the app fires by itself through
 * `Admoai.fireTracking(url)` can carry the pair of the one answer it came from.
 *
 * Bounded ([capacity] URLs, the oldest inserted evicted) and expiring ([maxAgeNanos] from being
 * remembered, each answer's association on its own), never written to disk. A URL that two remembered answers share, or that no
 * remembered answer holds, has no pair: it is fired unchanged. Thread-safe.
 */
internal class DecisionTimingRegistry(
    capacity: Int = DEFAULT_CAPACITY,
    private val maxAgeNanos: Long = DEFAULT_MAX_AGE_NANOS,
    private val nowNanos: () -> Long = ::monotonicNanos
) {
    /** One answer's pair for a URL, with the time that association alone was remembered. */
    private class Association(val timing: DecisionTiming, var rememberedNanos: Long)

    private val capacity = maxOf(capacity, 1)

    // Per URL: the newest two distinct live associations, oldest first. Two are enough to say "more than one".
    private val entries = LinkedHashMap<String, MutableList<Association>>()

    /** Remembers every URL of one answer with that answer's pair. */
    fun remember(urls: Collection<String>, timing: DecisionTiming) {
        if (urls.isEmpty()) return
        synchronized(this) {
            val at = nowNanos()
            for (url in urls.toSet()) {
                val list = entries[url] ?: mutableListOf<Association>().also { entries[url] = it }
                list.removeAll { isExpired(it.rememberedNanos, at) }
                val same = list.firstOrNull { it.timing == timing }
                if (same != null) {
                    same.rememberedNanos = at
                } else {
                    list.add(Association(timing, at))
                    while (list.size > MAX_ASSOCIATIONS) list.removeAt(0)
                }
            }
            while (entries.size > capacity) {
                val oldest = entries.keys.iterator()
                oldest.next()
                oldest.remove()
            }
        }
    }

    /** The pair of the one live answer that holds exactly [url], or null. */
    fun timingFor(url: String): DecisionTiming? = synchronized(this) {
        val list = entries[url] ?: return null
        val at = nowNanos() // one reading per lookup: every association is judged at the same instant
        list.removeAll { isExpired(it.rememberedNanos, at) }
        if (list.isEmpty()) {
            entries.remove(url)
            return null
        }
        list.singleOrNull()?.timing
    }

    /** How many URLs are remembered, expired ones included until they are next looked up. */
    val size: Int get() = synchronized(this) { entries.size }

    fun clear() = synchronized(this) { entries.clear() }

    private fun isExpired(rememberedNanos: Long, atNanos: Long) =
        atNanos > rememberedNanos && atNanos - rememberedNanos > maxAgeNanos

    companion object {
        const val DEFAULT_CAPACITY = 1000
        private const val MAX_ASSOCIATIONS = 2
        const val DEFAULT_MAX_AGE_NANOS = 30L * 60L * 1_000_000_000L
    }
}

/**
 * Hands a measured [DecisionTiming] to the parts of a decoded answer that fire first-party beacons,
 * and reads it back. The carriers are body properties, so the pair never becomes part of a model's
 * equality, hash, serialization or text.
 */
internal object DecisionTimingStamp {
    fun stamp(response: DecisionResponse, timing: DecisionTiming) {
        for (creative in creativesOf(response)) {
            creative.decisionTiming = timing
            // A creative without tracking of its own shares the SDK's default instance: leave that one alone.
            if (creative.tracking.hasFirstPartyUrls()) creative.tracking.decisionTiming = timing
            (creative.interactiveExperience as? InteractiveExperience.LeadGeneration)?.decisionTiming = timing
        }
    }

    /** The pair the answer was stamped with, or null (not measured, or a response built by hand). */
    fun timingOf(response: DecisionResponse): DecisionTiming? =
        creativesOf(response).firstNotNullOfOrNull { it.decisionTiming }

    /** Every first-party tracking URL the answer holds. Third-party trackers are never among them. */
    fun firstPartyUrls(response: DecisionResponse): Set<String> {
        val urls = LinkedHashSet<String>()
        fun add(items: List<TrackingDetail>?) {
            items?.forEach { urls += it.url }
        }
        for (creative in creativesOf(response)) {
            with(creative.tracking) {
                add(impressions)
                add(clicks)
                add(custom)
                add(videoEvents)
                add(completions)
            }
            for (point in creative.matchedPoints) {
                add(point.tracking?.views)
                add(point.tracking?.taps)
                add(point.tracking?.clicks)
            }
            for (slide in creative.slides) {
                add(slide.tracking?.views)
                add(slide.tracking?.clicks)
            }
        }
        return urls
    }

    private fun creativesOf(response: DecisionResponse): List<Creative> = response.data.orEmpty().flatMap {
        it.creatives
    }

    private fun com.admoai.sdk.model.response.TrackingInfo.hasFirstPartyUrls() =
        listOf(impressions, clicks, custom, videoEvents, completions).any { !it.isNullOrEmpty() }
}
