package com.admoai.sdk.interactive

import com.admoai.sdk.model.response.DecisionResponse
import com.admoai.sdk.model.response.InteractiveExperience
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Puts each Lead Generation descriptor's deadline on the monotonic clock when the decision response
 * arrives, so a device clock set wrong neither expires a fresh form nor keeps an old one open.
 *
 * The time left is measured on the server's own clock: `expiresAt` minus the response's `Date`
 * header. Without a readable `Date` header it is measured on the device clock at arrival. Either way
 * it is added to the monotonic time of arrival, so changing the device clock afterwards changes
 * nothing. Only without a monotonic clock is nothing stamped (the controller then judges
 * `expiresAt` against the device clock). The page's own `expired` answer still wins either way.
 */
internal object LeadFormDeadlines {
    fun stamp(
        response: DecisionResponse,
        dateHeader: String?,
        deviceNow: () -> Long = System::currentTimeMillis,
        elapsedRealtime: () -> Long?
    ) {
        val descriptors = response.data.orEmpty()
            .flatMap { it.creatives }
            .mapNotNull { it.interactiveExperience as? InteractiveExperience.LeadGeneration }
        if (descriptors.isEmpty()) return
        val arrival = elapsedRealtime() ?: return
        val serverNow = parseHttpDate(dateHeader) ?: deviceNow()
        descriptors.forEach { it.deadlineElapsedRealtimeMillis = arrival + (it.expiresAtEpochMillis - serverNow) }
    }

    /** An RFC 7231 `Date` header (IMF-fixdate) in epoch milliseconds, or null when absent or unreadable. */
    fun parseHttpDate(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("GMT")
            isLenient = false
        }
        return try {
            format.parse(value.trim())?.time
        } catch (_: ParseException) {
            null
        }
    }
}
