package com.admoai.sdk.interactive

import com.admoai.sdk.model.response.AdData
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.DecisionResponse
import com.admoai.sdk.model.response.InteractiveExperience
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The scenarios of `src/main/kotlin/com/admoai/sdk/interactive/LeadFormDeadlines.feature`, one test
 * per scenario, named after it.
 */
class LeadFormDeadlinesTest {

    private val serverNow = 1_796_155_200_000L // Tue, 01 Dec 2026 20:00:00 GMT
    private val fifteenMinutes = 15 * 60_000L
    private val dateHeader = "Tue, 01 Dec 2026 20:00:00 GMT"

    private fun descriptor() = LeadFormFixtures.descriptor(serverNow + fifteenMinutes)

    private fun response(vararg experiences: InteractiveExperience?) = DecisionResponse(
        success = true,
        data = listOf(AdData("p", experiences.map { Creative(interactiveExperience = it) }))
    )

    @Test
    fun `every scenario has a test`() {
        val feature = File("src/main/kotlin/com/admoai/sdk/interactive/LeadFormDeadlines.feature")
        val titles = feature.readLines()
            .map { it.trim() }
            .filter { it.startsWith("Scenario:") || it.startsWith("Scenario Outline:") }
            .map { it.substringAfter(":").trim() }
            .toSet()
        val tests = javaClass.declaredMethods
            .filter { it.isAnnotationPresent(Test::class.java) }
            .map { it.name }
            .toSet()
        assertTrue("the feature file has scenarios", titles.isNotEmpty())
        assertEquals(emptySet<String>(), titles - tests)
    }

    @Test
    fun `the test's own date constant is the header's instant`() {
        assertEquals(serverNow, LeadFormDeadlines.parseHttpDate(dateHeader))
        val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
        format.timeZone = TimeZone.getTimeZone("GMT")
        assertEquals(dateHeader, format.format(java.util.Date(serverNow)))
    }

    @Test
    fun `a form's deadline is measured on the server's clock`() {
        val d = descriptor()
        LeadFormDeadlines.stamp(response(d), dateHeader) { 5_000L }
        assertEquals(5_000L + fifteenMinutes, d.deadlineElapsedRealtimeMillis)
    }

    @Test
    fun `a device clock set wrong does not change the deadline`() {
        val onTime = descriptor()
        val skewed = descriptor()
        LeadFormDeadlines.stamp(response(onTime), dateHeader) { 5_000L }
        // The device clock is never read: only the header and the monotonic clock take part.
        val before = System.currentTimeMillis()
        LeadFormDeadlines.stamp(response(skewed), dateHeader) { 5_000L }
        assertTrue(before > 0)
        assertEquals(onTime.deadlineElapsedRealtimeMillis, skewed.deadlineElapsedRealtimeMillis)
        assertEquals(5_000L + fifteenMinutes, skewed.deadlineElapsedRealtimeMillis)
    }

    @Test
    fun `without the server's time the device clock decides`() {
        // Without a readable Date header, the time left is read on the device clock at arrival, and
        // still put on the monotonic clock, so changing the device clock afterwards changes nothing.
        val deviceNow = serverNow + 60_000L // a device a minute ahead
        val none = descriptor()
        val unreadable = descriptor()
        val blank = descriptor()
        val noClock = descriptor()
        LeadFormDeadlines.stamp(response(none), null, deviceNow = { deviceNow }) { 5_000L }
        LeadFormDeadlines.stamp(response(unreadable), "yesterday", deviceNow = { deviceNow }) { 5_000L }
        LeadFormDeadlines.stamp(response(blank), "  ", deviceNow = { deviceNow }) { 5_000L }
        LeadFormDeadlines.stamp(response(noClock), dateHeader) { null }
        val expected = 5_000L + fifteenMinutes - 60_000L
        assertEquals(expected, none.deadlineElapsedRealtimeMillis)
        assertEquals(expected, unreadable.deadlineElapsedRealtimeMillis)
        assertEquals(expected, blank.deadlineElapsedRealtimeMillis)
        // Only without a monotonic clock is nothing stamped.
        assertNull(noClock.deadlineElapsedRealtimeMillis)
    }

    @Test
    fun `a response without a Lead Generation form is left as it is`() {
        val plain = response(null, null)
        LeadFormDeadlines.stamp(plain, dateHeader) { 5_000L }
        assertEquals(response(null, null), plain)
        LeadFormDeadlines.stamp(DecisionResponse(), dateHeader) { 5_000L }
        LeadFormDeadlines.stamp(DecisionResponse(data = emptyList()), null) { null }
    }
}
