package com.admoai.sdk.interactive

import com.admoai.sdk.model.response.AdData
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.DecisionResponse
import com.admoai.sdk.model.response.InteractiveExperience
import io.ktor.client.engine.mock.respond
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.flow.first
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
        val ahead = descriptor()
        val behind = descriptor()
        // With the server's Date header, the device clock takes no part, however wrong it is.
        LeadFormDeadlines.stamp(response(onTime), dateHeader, deviceNow = { serverNow }) { 5_000L }
        LeadFormDeadlines.stamp(response(ahead), dateHeader, deviceNow = { serverNow + 16 * 60_000L }) { 5_000L }
        LeadFormDeadlines.stamp(response(behind), dateHeader, deviceNow = { serverNow - 3_600_000L }) { 5_000L }
        assertEquals(5_000L + fifteenMinutes, onTime.deadlineElapsedRealtimeMillis)
        assertEquals(onTime.deadlineElapsedRealtimeMillis, ahead.deadlineElapsedRealtimeMillis)
        assertEquals(onTime.deadlineElapsedRealtimeMillis, behind.deadlineElapsedRealtimeMillis)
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

    @Test
    fun `a decision response's Date header sets the deadline of its forms`() {
        val body = java.io.File("src/test/resources/fixtures/golden-wire/lead_generation.full.json").readText()
        val service = com.admoai.sdk.network.AdMoaiApiServiceImpl(
            com.admoai.sdk.config.SDKConfig(baseUrl = "https://api.tenant.example.invalid/", apiVersion = "2025-11-01"),
            io.ktor.client.engine.mock.MockEngine {
                respond(
                    body,
                    io.ktor.http.HttpStatusCode.OK,
                    io.ktor.http.headersOf(
                        io.ktor.http.HttpHeaders.ContentType to listOf("application/json"),
                        // the golden form expires at 2026-11-12T15:15:00Z: 15 minutes after this
                        io.ktor.http.HttpHeaders.Date to listOf("Thu, 12 Nov 2026 15:00:00 GMT")
                    )
                )
            },
            elapsedRealtime = { 7_000L }
        )
        val response = kotlinx.coroutines.runBlocking {
            service.requestAds(
                com.admoai.sdk.model.request.DecisionRequest(
                    placements = listOf(com.admoai.sdk.model.request.Placement(key = "home_feed"))
                )
            ).first()
        }
        val form = response.data!!.first().creatives.first().interactiveExperience
            as InteractiveExperience.LeadGeneration
        assertEquals(7_000L + fifteenMinutes, form.deadlineElapsedRealtimeMillis)
    }
}
