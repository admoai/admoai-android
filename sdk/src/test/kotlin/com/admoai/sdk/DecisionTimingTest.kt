package com.admoai.sdk

import com.admoai.sdk.config.SDKConfig
import com.admoai.sdk.exception.AdMoaiNetworkException
import com.admoai.sdk.interactive.FakeScheduler
import com.admoai.sdk.interactive.FakeTransport
import com.admoai.sdk.interactive.LeadFormController
import com.admoai.sdk.interactive.LeadFormFixtures
import com.admoai.sdk.interactive.LeadFormHost
import com.admoai.sdk.interactive.LeadFormLinkPurpose
import com.admoai.sdk.interactive.LeadFormPresentation
import com.admoai.sdk.interactive.LeadFormValueProvider
import com.admoai.sdk.interactive.LeadFormValues
import com.admoai.sdk.interactive.StandardAttributeKey
import com.admoai.sdk.model.request.DecisionRequest
import com.admoai.sdk.model.request.DecisionRequestBuilder
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.DecisionResponse
import com.admoai.sdk.model.response.InteractiveExperience
import com.admoai.sdk.model.response.matchedPoints
import com.admoai.sdk.model.response.slides
import com.admoai.sdk.network.AdMoaiApiService
import com.admoai.sdk.network.AdMoaiApiServiceImpl
import com.admoai.sdk.network.ThirdPartyTrackerDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.File
import java.util.Collections
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

/**
 * The scenarios of `DecisionTiming.feature`, one test per scenario named after it, plus the unit
 * tests of the appender, the clock arithmetic, the id and the registry.
 *
 * There is no Gherkin runner in this module, so `every scenario has a test` holds the binding.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DecisionTimingTest {

    private lateinit var server: MockWebServer
    private val dispatched = Collections.synchronizedList(mutableListOf<String>())
    private val logged = Collections.synchronizedList(mutableListOf<String>())

    private val parser = Json { ignoreUnknownKeys = true }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        Admoai.resetForTesting()
    }

    @After
    fun tearDown() {
        server.shutdown()
        Admoai.resetForTesting()
    }

    // ---- helpers ----

    private fun sdk(): Admoai {
        Admoai.initialize(
            SDKConfig(
                baseUrl = "http://127.0.0.1:${server.port}/",
                apiVersion = "2025-11-01",
                enableLogging = false
            )
        )
        val sdk = Admoai.getInstance()
        sdk.beaconObserver = { dispatched += it }
        sdk.logSink = { message, _, _ -> logged += message }
        // Beacons go to a host that never resolves: only the final URL the SDK hands over matters.
        return sdk
    }

    private fun request(): DecisionRequest = DecisionRequestBuilder().addPlacement("home").build()

    private fun trackedCreative(tag: String, extra: String = ""): String = """
        {
          "contents": [
            { "key": "matched_points", "type": "matched_points", "value": [
              { "id": "loc_$tag", "name": "Shop", "latitude": 1, "longitude": 2, "distance": 10,
                "tracking": {
                  "views":  [{ "key": "default", "url": "https://t.example/$tag/pin/view?e=tok%2Bpin" }],
                  "taps":   [{ "key": "default", "url": "https://t.example/$tag/pin/tap?e=tok" }],
                  "clicks": [{ "key": "default", "url": "https://t.example/$tag/pin/click?e=tok" }] } }
            ] },
            { "key": "slides", "type": "slides", "value": [
              { "slideId": "slide_$tag", "position": 1, "contents": [],
                "tracking": {
                  "views":  [{ "key": "slide_view", "url": "https://t.example/$tag/slide/view?e=tok" }],
                  "clicks": [{ "key": "default", "url": "https://t.example/$tag/slide/click?e=tok" }] } }
            ] }
          ],
          "advertiser": { "name": "Acme" },
          "tracking": {
            "impressions": [{ "key": "default", "url": "https://t.example/$tag/imp?e=tok%2Bimp&a=1" }],
            "clicks": [{ "key": "default", "url": "https://t.example/$tag/click?e=tok" }],
            "custom": [
              { "key": "expand", "url": "https://t.example/$tag/expand?e=tok" },
              { "key": "close", "url": "https://t.example/$tag/close?e=tok" },
              { "key": "asset_tap", "url": "https://t.example/$tag/asset?e=tok" },
              { "key": "other", "url": "https://t.example/$tag/other" }
            ],
            "videoEvents": [{ "key": "start", "url": "https://t.example/$tag/video?e=tok" }],
            "completions": [{ "key": "done", "url": "https://t.example/$tag/completion?e=tok" }],
            "thirdPartyTrackers": [
              { "trackerId": "imp", "eventType": "impression", "url": "https://agency.example/$tag/imp" },
              { "trackerId": "any", "eventType": "click", "matchType": "any", "url": "https://agency.example/$tag/click" }
            ]
          }$extra
        }
    """

    private fun decisionBody(vararg creatives: String): String =
        """{"success": true, "data": [{"placement": "home", "creatives": [${creatives.joinToString(",")}]}]}"""

    private fun enqueue(body: String, status: Int = 200, delayMs: Long = 0) {
        server.enqueue(
            MockResponse().setResponseCode(status).setBody(body)
                .addHeader("Content-Type", "application/json")
                .also { if (delayMs > 0) it.setBodyDelay(delayMs, TimeUnit.MILLISECONDS) }
        )
    }

    private fun answer(sdk: Admoai, vararg creatives: String): DecisionResponse {
        enqueue(decisionBody(*creatives))
        return runBlocking { sdk.requestAds(request()).first() }
    }

    private fun creativeOf(response: DecisionResponse): Creative = response.data!!.first().creatives.first()

    private fun pairOf(url: String): Pair<String, String> {
        val query = url.substringAfter('?').substringBefore('#').split('&').associate {
            it.substringBefore('=') to it.substringAfter('=', "")
        }
        return query.getValue("sdk_decision_latency_ms") to query.getValue("sdk_decision_request_id")
    }

    private val uuidV4 = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")

    // ---- the appender ----

    private val timing = DecisionTiming(latencyMs = 123, requestId = "11111111-2222-4333-8444-555555555555")
    private val added = "sdk_decision_latency_ms=123&sdk_decision_request_id=11111111-2222-4333-8444-555555555555"

    @Test
    fun `the appender adds the pair after the query or starts one`() {
        assertEquals("https://t/x?e=a%2Bb&z=1&$added", timing.appendedTo("https://t/x?e=a%2Bb&z=1"))
        assertEquals("https://t/x?$added", timing.appendedTo("https://t/x"))
        assertEquals("https://t/x?$added", timing.appendedTo("https://t/x?"))
        assertEquals("https://t/x?a=1&$added", timing.appendedTo("https://t/x?a=1&"))
        assertEquals("https://t/x?a=1&$added#frag", timing.appendedTo("https://t/x?a=1#frag"))
        assertEquals("https://t/x?$added#frag?x", timing.appendedTo("https://t/x#frag?x"))
    }

    @Test
    fun `a question mark inside the query is not the query delimiter`() {
        assertEquals("https://h/v1/tracking?e=abc?&$added", timing.appendedTo("https://h/v1/tracking?e=abc?"))
        assertEquals("https://h/v1/tracking?e=a?b&$added", timing.appendedTo("https://h/v1/tracking?e=a?b"))
        assertEquals("https://h/v1/tracking??&$added", timing.appendedTo("https://h/v1/tracking??"))
        assertEquals("https://h/x?$added#f", timing.appendedTo("https://h/x?#f"))
    }

    @Test
    fun `the appender keeps the original characters byte identical`() {
        val original = "https://t.example/v1/tracking?e=ab%2Fcd%3D%3D.x_y-z~%7E%41&k=%20"
        val out = timing.appendedTo(original)
        assertTrue(out.startsWith("$original&"))
        assertEquals(original, out.removeSuffix("&$added"))
    }

    @Test
    fun `the appender adds the form load time only when given and never negative`() {
        assertEquals("https://t/x?$added&sdk_form_load_latency_ms=250", timing.appendedTo("https://t/x", 250))
        assertEquals("https://t/x?$added&sdk_form_load_latency_ms=0", timing.appendedTo("https://t/x", -5))
        assertEquals("https://t/x?$added", timing.appendedTo("https://t/x", null))
    }

    @Test
    fun `the appender leaves a URL that names any timing value unchanged`() {
        val names = listOf(
            "sdk_decision_latency_ms=9",
            "sdk_decision_request_id=abc",
            "sdk_form_load_latency_ms=1",
            "sdk%5Fdecision%5Flatency%5Fms=9",
            "sdk_decision_request_id",
            "a=1&sdk_decision_latency_ms=9&b=2"
        )
        for (query in names) {
            val url = "https://t/x?$query#f"
            assertEquals(url, timing.appendedTo(url, 5))
        }
        // A look-alike is not one of them.
        val other = "https://t/x?xsdk_decision_latency_ms=9"
        assertTrue(timing.appendedTo(other).contains("&sdk_decision_latency_ms=123"))
    }

    @Test
    fun `whole milliseconds are floored and never negative`() {
        assertEquals(0L, DecisionTiming.wholeMilliseconds(5, 5))
        assertEquals(0L, DecisionTiming.wholeMilliseconds(10, 4))
        assertEquals(0L, DecisionTiming.wholeMilliseconds(0, 999_999))
        assertEquals(1L, DecisionTiming.wholeMilliseconds(0, 1_000_000))
        assertEquals(1L, DecisionTiming.wholeMilliseconds(100, 1_999_999 + 100))
        assertEquals(300L, DecisionTiming.wholeMilliseconds(7, 300_500_007))
    }

    @Test
    fun `request ids are lowercase UUID v4 and differ`() {
        val ids = (1..50).map { DecisionTiming.newRequestId() }
        assertTrue(ids.all { uuidV4.matches(it) })
        assertEquals(50, ids.toSet().size)
        assertNotEquals(DecisionTiming.newRequestId(), DecisionTiming.newRequestId())
    }

    // ---- the registry ----

    private var nanos = 0L
    private val minute = 60L * 1_000_000_000L

    private fun registry(capacity: Int = 1000) = DecisionTimingRegistry(capacity, 30 * minute) { nanos }

    @Test
    fun `the registry finds a remembered URL and not an unknown one`() {
        val r = registry()
        r.remember(listOf("a", "b"), timing)
        assertEquals(timing, r.timingFor("a"))
        assertEquals(timing, r.timingFor("b"))
        assertNull(r.timingFor("c"))
    }

    @Test
    fun `the registry does not hand out a URL two answers share`() {
        val r = registry()
        val other = DecisionTiming(5, "99999999-2222-4333-8444-555555555555")
        r.remember(listOf("a", "b"), timing)
        r.remember(listOf("a", "c"), other)
        assertNull(r.timingFor("a"))
        assertEquals(timing, r.timingFor("b"))
        assertEquals(other, r.timingFor("c"))
        // the same answer remembering a URL again is not a second answer
        r.remember(listOf("b"), timing)
        assertEquals(timing, r.timingFor("b"))
    }

    @Test
    fun `each answer's association expires on its own`() {
        val r = registry()
        val other = DecisionTiming(5, "99999999-2222-4333-8444-555555555555")
        r.remember(listOf("a"), timing)
        nanos = 20 * minute
        r.remember(listOf("a"), other)
        nanos = 25 * minute
        assertNull("two live answers", r.timingFor("a"))
        nanos = 31 * minute
        assertEquals("the first expired, the second is alone", other, r.timingFor("a"))
        nanos = 51 * minute
        assertNull("both expired", r.timingFor("a"))
    }

    @Test
    fun `remembering the same pair again refreshes its time`() {
        val r = registry()
        r.remember(listOf("a"), timing)
        nanos = 20 * minute
        r.remember(listOf("a"), timing)
        nanos = 45 * minute
        assertEquals(timing, r.timingFor("a"))
    }

    @Test
    fun `the registry forgets after thirty minutes`() {
        val r = registry()
        r.remember(listOf("a"), timing)
        nanos = 30 * minute
        assertEquals("exactly 30 minutes is still live", timing, r.timingFor("a"))
        nanos = 30 * minute - 1
        assertEquals(timing, r.timingFor("a"))
        nanos = 30 * minute + 1
        assertNull("just over 30 minutes is gone", r.timingFor("a"))
        assertEquals(0, r.size)
    }

    @Test
    fun `a lookup reads the clock once and judges every association at that instant`() {
        var reads = 0
        val ticking = DecisionTimingRegistry(1000, 25L) { 10L * ++reads }
        val other = DecisionTiming(5, "99999999-2222-4333-8444-555555555555")
        ticking.remember(listOf("a"), timing) // read 1: timing at 10
        ticking.remember(listOf("a"), other) // read 2: other at 20
        ticking.remember(listOf("a"), timing) // read 3: timing refreshed to 30
        val before = reads
        // One read (40): ages are 10 and 20, both live, so the URL is shared. A second read (50)
        // would age `other` to 30 and wrongly leave `timing` alone.
        assertNull(ticking.timingFor("a"))
        assertEquals("one clock read per lookup", before + 1, reads)
    }

    @Test
    fun `an expired URL served by a new answer belongs to the new answer alone`() {
        val r = registry()
        val other = DecisionTiming(5, "99999999-2222-4333-8444-555555555555")
        r.remember(listOf("a"), timing)
        nanos = 31 * minute
        r.remember(listOf("a"), other)
        assertEquals(other, r.timingFor("a"))
    }

    @Test
    fun `the registry keeps at most its capacity and drops the oldest first`() {
        val r = registry(capacity = 3)
        r.remember(listOf("a", "b"), timing)
        r.remember(listOf("c", "d"), timing)
        assertEquals(3, r.size)
        assertNull(r.timingFor("a"))
        assertEquals(timing, r.timingFor("b"))
        assertEquals(timing, r.timingFor("d"))
        assertEquals(1000, DecisionTimingRegistry.DEFAULT_CAPACITY)
        assertEquals(30 * minute, DecisionTimingRegistry.DEFAULT_MAX_AGE_NANOS)
    }

    @Test
    fun `the registry is cleared where the view ledgers are`() {
        val sdk = sdk()
        sdk.decisionTimings.remember(listOf("a"), timing)
        Admoai.initialize(SDKConfig(baseUrl = "http://127.0.0.1:${server.port}/"))
        assertEquals(0, Admoai.getInstance().decisionTimings.size)
        Admoai.getInstance().decisionTimings.remember(listOf("a"), timing)
        val instance = Admoai.getInstance()
        Admoai.resetForTesting()
        assertEquals(0, instance.decisionTimings.size)
    }

    @Test
    fun `the registry is safe to use from many threads`() {
        val r = registry(capacity = 50)
        val threads = (1..8).map { n ->
            Thread {
                repeat(500) { i ->
                    r.remember(listOf("u${n}_$i"), timing)
                    r.timingFor("u${n}_$i")
                }
            }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertTrue(r.size <= 50)
    }

    // ---- BR-1 ----

    @Test
    fun `the network time stops when the whole body is in memory`() {
        val sdk = sdk()
        enqueue(decisionBody(trackedCreative("slow")), delayMs = 300)
        val response = runBlocking { sdk.requestAds(request()).first() }
        val measured = DecisionTimingStamp.timingOf(response)!!
        println("delayed-body measurement: latencyMs=${measured.latencyMs}")
        assertTrue("measured ${measured.latencyMs} ms for a body delayed 300 ms", measured.latencyMs >= 300)
        assertTrue("measured ${measured.latencyMs} ms", measured.latencyMs < 5_000)
    }

    @Test
    fun `the time is read on the injected monotonic clock around the transport call only`() {
        val ticks = ArrayDeque(listOf(1_000_000_000L, 1_042_900_000L))
        val service = AdMoaiApiServiceImpl(
            SDKConfig(baseUrl = "https://decision.test/", apiVersion = "2025-11-01"),
            MockEngine { respond(decisionBody(trackedCreative("clk")), HttpStatusCode.OK, jsonHeaders) },
            monotonicNanos = { ticks.removeFirst() }
        )
        val response = runBlocking { service.requestAds(request()).first() }
        assertEquals(42L, DecisionTimingStamp.timingOf(response)!!.latencyMs)
        assertTrue(ticks.isEmpty())
    }

    private val jsonHeaders = io.ktor.http.headersOf(io.ktor.http.HttpHeaders.ContentType, "application/json")

    // ---- BR-2 ----

    @Test
    fun `an answer that fails measures nothing`() {
        val sdk = sdk()
        for (status in listOf(400, 422, 500, 503)) {
            enqueue("""{"success":false,"errors":[]}""", status)
            try {
                runBlocking { sdk.requestAds(request()).first() }
                fail("$status should fail")
            } catch (_: com.admoai.sdk.exception.AdMoaiException) {
            }
        }
        enqueue("this is not json")
        try {
            runBlocking { sdk.requestAds(request()).first() }
            fail("an undecodable body should fail")
        } catch (_: com.admoai.sdk.exception.AdMoaiException) {
        }
        server.shutdown()
        try {
            runBlocking { sdk.requestAds(request()).first() }
            fail("a dead server should fail")
        } catch (_: com.admoai.sdk.exception.AdMoaiException) {
        }
        assertEquals(0, sdk.decisionTimings.size)
        sdk.fireTracking("https://t.example/never/served?e=tok")
        assertTrue(dispatched.none { it.contains("sdk_decision") })
    }

    // ---- BR-3 ----

    @Test
    fun `each answer has its own id`() {
        val sdk = sdk()
        val first = DecisionTimingStamp.timingOf(answer(sdk, trackedCreative("one")))!!
        val second = DecisionTimingStamp.timingOf(answer(sdk, trackedCreative("two")))!!
        assertTrue(uuidV4.matches(first.requestId))
        assertTrue(uuidV4.matches(second.requestId))
        assertNotEquals(first.requestId, second.requestId)
        assertTrue(first.latencyMs >= 0 && second.latencyMs >= 0)
        sdk.fireImpression(creativeOf(answer(sdk, trackedCreative("three"))).tracking)
        sdk.fireTracking("https://t.example/one/imp?e=tok%2Bimp&a=1")
        sdk.fireTracking("https://t.example/two/imp?e=tok%2Bimp&a=1")
        val (_, idOne) = pairOf(dispatched[1])
        val (_, idTwo) = pairOf(dispatched[2])
        assertEquals(first.requestId, idOne)
        assertEquals(second.requestId, idTwo)
    }

    // ---- BR-4 ----

    @Test
    fun `every first-party beacon of an answer carries the pair`() {
        val sdk = sdk()
        val response = answer(sdk, trackedCreative("all"))
        val creative = creativeOf(response)
        val expected = DecisionTimingStamp.timingOf(response)!!
        val point = creative.matchedPoints.single()
        val slide = creative.slides.single()

        sdk.fireImpression(creative.tracking)
        sdk.fireClick(creative.tracking)
        sdk.fireCustomEvent(creative.tracking, "other")
        sdk.fireExpand(creative.tracking)
        sdk.fireClose(creative.tracking)
        sdk.fireAssetTap(creative.tracking)
        sdk.fireVideoEvent(creative.tracking, "start")
        sdk.fireCompletion(creative.tracking, "done")
        sdk.trackPointView(point)
        sdk.trackPointTap(point)
        sdk.trackPointClick(point)
        sdk.trackSlideView(slide)
        sdk.trackSlideClick(slide, creative)

        assertEquals(13, dispatched.size)
        for (url in dispatched) {
            assertEquals(url, expected.latencyMs.toString() to expected.requestId, pairOf(url))
        }
        // the opaque token keeps its original characters
        assertTrue(dispatched[0].startsWith("https://t.example/all/imp?e=tok%2Bimp&a=1&sdk_decision_latency_ms="))
        assertTrue(dispatched.any { it.startsWith("https://t.example/all/pin/view?e=tok%2Bpin&sdk_decision_") })
    }

    @Test
    fun `a beacon that already holds a timing value is sent unchanged`() {
        val sdk = sdk()
        val tagged = "https://t.example/own/imp?e=tok&sdk_decision_latency_ms=7"
        val response = answer(
            sdk,
            """{"tracking": {"impressions": [{"key": "default", "url": "$tagged"}]}}"""
        )
        sdk.fireImpression(creativeOf(response).tracking)
        sdk.fireTracking(tagged)
        assertEquals(listOf(tagged, tagged), dispatched.toList())
    }

    @Test
    fun `pin and slide views are still reported once`() {
        val sdk = sdk()
        val creative = creativeOf(answer(sdk, trackedCreative("dedupe")))
        val point = creative.matchedPoints.single()
        val slide = creative.slides.single()
        sdk.trackPointViews(listOf(point, point))
        sdk.trackPointViews(creative.matchedPoints)
        sdk.trackSlideViews(listOf(slide))
        sdk.trackSlideView(creative.slides.single())
        assertEquals(2, dispatched.size)
        assertTrue(dispatched.all { it.contains("sdk_decision_request_id=") })
        // the ledgers hold the original URLs: they are claimed, the fired ones are not
        assertFalse(sdk.pinViewLedger.claim("https://t.example/dedupe/pin/view?e=tok%2Bpin"))
        assertFalse(sdk.slideViewLedger.claim("https://t.example/dedupe/slide/view?e=tok"))
        assertTrue(sdk.pinViewLedger.claim(dispatched[0]))
    }

    // ---- BR-5 ----

    private class Host : LeadFormHost {
        override fun onRequestClose(controller: LeadFormController) {}

        override fun onOpenExternalLink(controller: LeadFormController, purpose: LeadFormLinkPurpose, url: String) {}
    }

    private val noValues = object : LeadFormValueProvider {
        override fun availableKeys(): Set<StandardAttributeKey> = emptySet()

        override fun lookUpValues(keys: Set<StandardAttributeKey>, completion: LeadFormValues) =
            completion.complete(emptyMap())
    }

    private var formNanos = 0L
    private val formTransport = FakeTransport()
    private val formFired = mutableListOf<String>()

    private fun form(stamped: Boolean = true): LeadFormController {
        val descriptor = LeadFormFixtures.descriptor()
        if (stamped) descriptor.decisionTiming = timing
        return LeadFormController(
            descriptor = descriptor.formExperience,
            presentation = LeadFormPresentation.FULL_SCREEN,
            host = Host(),
            transportFactory = { formTransport },
            clock = { 0L },
            channel = LeadFormFixtures.channel,
            valueProvider = noValues,
            fireTracking = { formFired += it },
            scheduler = FakeScheduler(),
            monotonicNanos = { formNanos }
        )
    }

    private fun activate(c: LeadFormController) {
        c.open()
        formTransport.page("activated")
        formTransport.page("prefill-applied")
        c.setVisible(true)
    }

    @Test
    fun `a lead form event carries the pair and the form load time`() {
        val c = form()
        formNanos = 5 * minute
        c.prepare()
        formTransport.page("bridge-ready")
        formNanos += 250_900_000L
        formTransport.page("prepared")
        formNanos += 60 * minute // time spent after the page was prepared is not form load time
        activate(c)
        formTransport.say(LeadFormFixtures.eventMessage("form_open"))
        val given = LeadFormFixtures.eventUrl("form_open")
        assertEquals(listOf("$given&$added&sdk_form_load_latency_ms=250"), formFired)
    }

    @Test
    fun `the form load time restarts with each load of the page`() {
        val c = form()
        formNanos = 0
        c.prepare()
        formTransport.loadFailed(500)
        formNanos = 10 * minute
        c.retry()
        formTransport.page("bridge-ready")
        formNanos += 40_000_000L
        formTransport.page("prepared")
        activate(c)
        formTransport.say(LeadFormFixtures.eventMessage("form_open"))
        assertTrue(formFired.single().endsWith("&sdk_form_load_latency_ms=40"))
    }

    @Test
    fun `a page that reloads itself before activation reports no form load time`() {
        val c = form()
        formNanos = 0
        c.prepare()
        formTransport.page("bridge-ready")
        formNanos += 250_000_000L
        formTransport.page("prepared")
        // The page reloaded by itself: the SDK cannot know when that load began.
        formNanos += 10 * minute
        formTransport.page("bridge-ready")
        formNanos += 40_000_000L
        formTransport.page("prepared")
        activate(c)
        formTransport.say(LeadFormFixtures.eventMessage("form_open"))
        val given = LeadFormFixtures.eventUrl("form_open")
        assertEquals(listOf("$given&$added"), formFired)
    }

    @Test
    fun `a form that never reached prepared sends the pair only`() {
        // The controller clears the events with every reload and a page only authorizes events once it
        // is prepared, so a form event before `prepared` cannot be provoked through the page; the rule
        // lives in the one place that builds the address: no measured load time, no value for it.
        val c = form()
        c.prepare()
        formTransport.page("bridge-ready")
        // no `prepared` was answered: nothing was measured
        val url = timing.appendedTo(LeadFormFixtures.eventUrl("form_open"), formLoadMs = null)
        assertEquals("${LeadFormFixtures.eventUrl("form_open")}&$added", url)
        assertFalse(url.contains("sdk_form_load_latency_ms"))
        assertTrue(formFired.isEmpty())
    }

    @Test
    fun `a form event is sent with the same address on every retry`() = runTest(StandardTestDispatcher()) {
        Admoai.initialize(SDKConfig(baseUrl = "https://test.admoai.com", apiVersion = "2025-11-01"))
        val sdk = Admoai.getInstance()
        sdk.sdkScope = this
        sdk.logSink = { _, _, _ -> }
        val api = mockk<AdMoaiApiService>(relaxed = true)
        sdk.apiService = api
        val seen = mutableListOf<String>()
        coEvery { api.fireTrackingUrl(any()) } answers {
            seen += firstArg<String>()
            flow { throw AdMoaiNetworkException("down", statusCode = 503) }
        }
        val descriptor = LeadFormFixtures.descriptor().also { it.decisionTiming = timing }
        val c = LeadFormController(
            descriptor = descriptor.formExperience,
            presentation = LeadFormPresentation.FULL_SCREEN,
            host = Host(),
            transportFactory = { formTransport },
            clock = { 0L },
            channel = LeadFormFixtures.channel,
            valueProvider = noValues,
            fireTracking = sdk::fireFormEvent,
            scheduler = FakeScheduler(),
            monotonicNanos = { formNanos }
        )
        c.prepare()
        formTransport.page("bridge-ready")
        formNanos += 77_000_000L
        formTransport.page("prepared")
        activate(c)
        formTransport.say(LeadFormFixtures.eventMessage("form_open"))
        runCurrent()
        advanceTimeBy(1_000)
        runCurrent()
        advanceTimeBy(2_000)
        runCurrent()
        advanceUntilIdle()
        assertEquals(3, seen.size)
        assertEquals(1, seen.toSet().size)
        assertTrue(seen.first().endsWith("&$added&sdk_form_load_latency_ms=77"))
        coVerify(exactly = 3) { api.fireTrackingUrl(seen.first()) }
    }

    @Test
    fun `a lead form without a pair fires its events unchanged`() {
        val c = form(stamped = false)
        c.prepare()
        formTransport.page("bridge-ready")
        formNanos += 90_000_000L
        formTransport.page("prepared")
        activate(c)
        formTransport.say(LeadFormFixtures.eventMessage("form_open"))
        assertEquals(listOf(LeadFormFixtures.eventUrl("form_open")), formFired)
    }

    // ---- BR-6 ----

    @Test
    fun `fireTracking carries the pair of the one answer that served the URL`() {
        val sdk = sdk()
        val expected = DecisionTimingStamp.timingOf(answer(sdk, trackedCreative("served")))!!
        sdk.fireTracking("https://t.example/served/imp?e=tok%2Bimp&a=1")
        sdk.fireTracking("https://t.example/served/pin/tap?e=tok")
        sdk.fireTracking("https://t.example/served/slide/click?e=tok")
        sdk.fireTracking("https://t.example/unknown/imp?e=tok")
        assertEquals(expected.latencyMs.toString() to expected.requestId, pairOf(dispatched[0]))
        assertEquals(expected.latencyMs.toString() to expected.requestId, pairOf(dispatched[1]))
        assertEquals(expected.latencyMs.toString() to expected.requestId, pairOf(dispatched[2]))
        assertEquals("https://t.example/unknown/imp?e=tok", dispatched[3])
    }

    @Test
    fun `a URL served by two answers is sent unchanged`() {
        val sdk = sdk()
        answer(sdk, trackedCreative("same"))
        answer(sdk, trackedCreative("same"))
        sdk.fireTracking("https://t.example/same/imp?e=tok%2Bimp&a=1")
        assertEquals(listOf("https://t.example/same/imp?e=tok%2Bimp&a=1"), dispatched.toList())
    }

    @Test
    fun `the memory of answers is bounded and expires`() {
        `the registry keeps at most its capacity and drops the oldest first`()
        `the registry forgets after thirty minutes`()
        `the registry is cleared where the view ledgers are`()
    }

    // ---- BR-7 ----

    @Test
    fun `third-party trackers and exported requests never carry the pair`() {
        val sdk = sdk()
        val thirdParty = Collections.synchronizedList(mutableListOf<String>())
        sdk.thirdPartyDispatcher = ThirdPartyTrackerDispatcher(
            engine = MockEngine { request ->
                thirdParty += request.url.toString()
                respond("", HttpStatusCode.OK)
            },
            scopeProvider = { sdk.sdkScope }
        ) { _, _ -> }
        val creative = creativeOf(answer(sdk, trackedCreative("tp")))
        sdk.fireImpression(creative.tracking)
        sdk.fireClick(creative.tracking)
        val deadline = System.currentTimeMillis() + 3_000
        while (thirdParty.size < 2 && System.currentTimeMillis() < deadline) Thread.sleep(20)
        assertEquals(2, thirdParty.size)
        assertTrue(thirdParty.none { it.contains("sdk_decision") })
        assertTrue(dispatched.all { it.contains("sdk_decision_request_id=") })
        // a third-party URL is not remembered either
        sdk.fireTracking("https://agency.example/tp/imp")
        assertEquals("https://agency.example/tp/imp", dispatched.last())

        val exported = sdk.getHttpRequestData(request())
        assertFalse(exported.url.contains("sdk_"))
        assertFalse(exported.body.orEmpty().contains("sdk_decision"))
        assertTrue(exported.headers.values.none { it.contains("sdk_decision") })
    }

    @Test
    fun `the request on the wire is the one the SDK always sent`() {
        val sdk = sdk()
        val final = sdk.prepareFinalDecisionRequest(request())
        enqueue(decisionBody(trackedCreative("wire")))
        runBlocking { sdk.requestAds(request()).first() }
        val now = server.takeRequest(3, TimeUnit.SECONDS)!!

        // What `setBody(request)` through ContentNegotiation sent before the timing was added.
        val before = HttpClient(CIO) {
            install(ContentNegotiation) {
                json(
                    Json {
                        ignoreUnknownKeys = true
                        isLenient = true
                        encodeDefaults = true
                        explicitNulls = false
                        coerceInputValues = true
                    }
                )
            }
        }
        enqueue(decisionBody())
        runBlocking {
            before.post("http://127.0.0.1:${server.port}/v1/decision") {
                contentType(ContentType.Application.Json)
                setBody(final)
            }
        }
        val old = server.takeRequest(3, TimeUnit.SECONDS)!!
        before.close()

        assertEquals(old.body.readByteString(), now.body.readByteString())
        assertEquals(old.getHeader("Content-Type"), now.getHeader("Content-Type"))
        assertEquals("application/json", now.getHeader("Content-Type"))
        assertEquals("/v1/decision", now.path)
    }

    // ---- BR-13 ----

    @Test
    fun `nothing is logged and the models do not print the pair`() {
        val sdk = sdk()
        val response = answer(sdk, trackedCreative("quiet"))
        val creative = creativeOf(response)
        sdk.fireImpression(creative.tracking)
        sdk.fireTracking("https://t.example/quiet/imp?e=tok%2Bimp&a=1")
        sdk.fireTracking("not a url")
        val id = DecisionTimingStamp.timingOf(response)!!.requestId
        val shown = listOf(
            timing.toString(),
            response.toString(),
            creative.toString(),
            creative.tracking.toString(),
            creative.matchedPoints.toString(),
            creative.slides.toString()
        )
        assertEquals("DecisionTiming(<redacted>)", timing.toString())
        for (text in shown) {
            assertFalse(text.contains(id))
            assertFalse(text.contains("sdk_decision"))
        }
        val descriptor = LeadFormFixtures.descriptor().also { it.decisionTiming = timing }
        assertFalse(descriptor.toString().contains(timing.requestId))
        for (line in logged) {
            assertFalse(line, line.contains(id) || line.contains("sdk_decision") || line.contains("t.example"))
        }
    }

    // ---- public API ----

    @Test
    fun `the pair is never part of a model's identity`() {
        val sdk = sdk()
        val body = decisionBody(trackedCreative("eq"))
        enqueue(body)
        val timed = runBlocking { sdk.requestAds(request()).first() }
        val plain = parser.decodeFromString(DecisionResponse.serializer(), body)
        assertNull(DecisionTimingStamp.timingOf(plain))
        assertNotNull(DecisionTimingStamp.timingOf(timed))
        assertEquals(plain, timed)
        assertEquals(plain.hashCode(), timed.hashCode())
        val a = creativeOf(plain)
        val b = creativeOf(timed)
        assertEquals(a.tracking, b.tracking)
        assertEquals(a.tracking.hashCode(), b.tracking.hashCode())
        assertEquals(a.matchedPoints, b.matchedPoints)
        assertEquals(a.slides, b.slides)
        assertEquals(a.slides.hashCode(), b.slides.hashCode())
        val one = LeadFormFixtures.descriptor()
        val two = LeadFormFixtures.descriptor().also { it.decisionTiming = timing }
        assertEquals(one, two)
        assertEquals(one.hashCode(), two.hashCode())
        // and it is not serialized
        assertFalse(Json.encodeToString(DecisionResponse.serializer(), timed).contains("sdk_decision"))
        assertFalse(Json.encodeToString(DecisionResponse.serializer(), timed).contains("decisionTiming"))
    }

    @Test
    fun `a copy of a timed model fires unchanged`() {
        val sdk = sdk()
        val creative = creativeOf(answer(sdk, trackedCreative("copy")))
        val copy = creative.tracking.copy()
        sdk.fireImpression(copy)
        // fireImpression of a copy has no pair of its own; it is fired as given.
        assertEquals("https://t.example/copy/imp?e=tok%2Bimp&a=1", dispatched.single())
    }

    @Test
    fun `every scenario has a test`() {
        val feature = File("src/main/kotlin/com/admoai/sdk/DecisionTiming.feature")
        val titles = feature.readLines()
            .map { it.trim() }
            .filter { it.startsWith("Scenario:") }
            .map { it.removePrefix("Scenario:").trim() }
            .toSet()
        val tests = javaClass.declaredMethods
            .filter { it.isAnnotationPresent(Test::class.java) }
            .map { it.name }
            .toSet()
        assertTrue("the feature file has scenarios", titles.isNotEmpty())
        assertEquals(emptySet<String>(), titles - tests)
    }
}
