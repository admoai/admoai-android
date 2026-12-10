@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.admoai.sdk.interactive

import android.content.Context
import android.view.View
import com.admoai.sdk.Admoai
import com.admoai.sdk.Admoai.LogLevel
import com.admoai.sdk.config.SDKConfig
import com.admoai.sdk.exception.AdMoaiNetworkException
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.InteractiveExperience
import com.admoai.sdk.network.AdMoaiApiService
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The scenarios of `src/main/kotlin/com/admoai/sdk/interactive/LeadFormController.feature`, one test
 * per scenario, named after it, against a fake [BridgeTransport] that records what the controller
 * loads and sends and lets the test play the page with the contract's own runtime fixtures.
 */
class LeadFormControllerTest {

    private val root = "src/test/resources/interactive-experience-contract/bridge"
    private val context = Json.parseToJsonElement(File("$root/context.json").readText()).jsonObject
    private val instanceId = context.getValue("instanceId").jsonPrimitive.content
    private val channel = context.getValue("channel").jsonPrimitive.content

    private class FakeHost : LeadFormHost {
        val closes = mutableListOf<LeadFormController>()
        val links = mutableListOf<Pair<LeadFormLinkPurpose, String>>()

        override fun onRequestClose(controller: LeadFormController) {
            closes += controller
        }

        override fun onOpenExternalLink(controller: LeadFormController, purpose: LeadFormLinkPurpose, url: String) {
            links += purpose to url
        }
    }

    private val token = "tok_secret_value_123"
    private val launchUrl = "https://api.tenant.example.invalid/interactive-experiences/runtime/index.html"
    private var now = 0L
    private var expiresAt = 1_000_000L
    private var factoryCalls = 0
    private val transport = FakeTransport()
    private val scheduler = FakeScheduler()
    private val fired = mutableListOf<String>()
    private val host = FakeHost()

    private fun descriptor(expires: Long = expiresAt, instance: String = instanceId) =
        InteractiveExperience.LeadGeneration(
            formId = "form_01KG000000000000000000F001",
            formInstanceId = instance,
            preparedVersionId = "form_version_01KG000000000000000000V002",
            expiresAtEpochMillis = expires,
            prefillAttributeKeys = listOf(StandardAttributeKey.FULL_NAME, StandardAttributeKey.EMAIL),
            launchUrl = launchUrl,
            preparationToken = token
        )

    private val logs = mutableListOf<String>()

    private fun emptyProvider() = object : LeadFormValueProvider {
        override fun availableKeys(): Set<StandardAttributeKey> = emptySet()

        override fun lookUpValues(keys: Set<StandardAttributeKey>, completion: LeadFormValues) =
            completion.complete(emptyMap())
    }

    private fun controller(
        presentation: LeadFormPresentation = LeadFormPresentation.FULL_SCREEN,
        on: FakeTransport = transport
    ) = LeadFormController(
        descriptor = descriptor().formExperience,
        presentation = presentation,
        host = host,
        transportFactory = {
            factoryCalls++
            on
        },
        clock = { now },
        channel = channel,
        log = { logs += it },
        valueProvider = emptyProvider(),
        fireTracking = { fired += it },
        scheduler = scheduler
    )

    private fun parse(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun sentTypes() = transport.sentTypes()

    private fun sentOf(type: String) = transport.sent.map { parse(it) }
        .filter { it.getValue("type").jsonPrimitive.content == type }

    /** The page speaks: the contract's own runtime fixture, as the page would send it. */
    private fun page(name: String) = transport.page(name)

    private fun pageRaw(text: String) = transport.say(text)

    private fun prepared(c: LeadFormController) {
        c.prepare()
        page("bridge-ready")
        page("prepared")
    }

    private fun readyToShow(c: LeadFormController) {
        prepared(c)
        c.open()
        page("activated")
        page("prefill-applied")
    }

    private fun visible(c: LeadFormController) {
        readyToShow(c)
        c.setVisible(true)
    }

    private fun websiteRequest(): String {
        val base = parse(File("$root/runtime-to-app/request-external-url.json").readText())
        val payload = JsonObject(
            base.getValue("payload").jsonObject +
                mapOf(
                    "purpose" to JsonPrimitive("website_cta"),
                    "url" to JsonPrimitive("https://advertiser.example.invalid/")
                )
        )
        return JsonObject(base + ("payload" to payload)).toString()
    }

    @Before
    fun setUp() {
        Admoai.resetForTesting()
    }

    @After
    fun tearDown() {
        Admoai.resetForTesting()
    }

    private fun optedInSdk() {
        Admoai.initialize(
            SDKConfig(baseUrl = "https://test.admoai.com", apiVersion = "2025-11-01", networkClientEngine = null)
        )
        Admoai.getInstance().secureFormSurfaceAvailable = { true }
        Admoai.getInstance().enableInteractiveExperiences(emptyProvider())
    }

    private fun creative(experience: InteractiveExperience?) = Creative(interactiveExperience = experience)

    @Test
    fun `every scenario has a test`() {
        val feature = File("src/main/kotlin/com/admoai/sdk/interactive/LeadFormController.feature")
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
    fun `an app that has not opted in gets no controller`() {
        Admoai.initialize(
            SDKConfig(baseUrl = "https://test.admoai.com", apiVersion = "2025-11-01", networkClientEngine = null)
        )
        Admoai.getInstance().secureFormSurfaceAvailable = { true }
        val got = Admoai.getInstance().createLeadFormController(
            mockk<Context>(relaxed = true),
            creative(descriptor(System.currentTimeMillis() + 60_000)),
            LeadFormPresentation.INLINE,
            host
        )
        assertNull(got)
    }

    @Test
    fun `a creative without a usable descriptor gets no controller`() {
        optedInSdk()
        val ctx = mockk<Context>(relaxed = true)
        val sdk = Admoai.getInstance()
        assertNull(
            sdk.createLeadFormController(
                ctx,
                creative(InteractiveExperience.Unsupported("lead_generation")),
                LeadFormPresentation.INLINE,
                host
            )
        )
        assertNull(sdk.createLeadFormController(ctx, creative(null), LeadFormPresentation.INLINE, host))
        // An instance the bridge contract does not allow never reaches a controller (nor throws).
        assertNull(
            sdk.createLeadFormController(
                ctx,
                creative(descriptor(instance = "not a valid instance")),
                LeadFormPresentation.INLINE,
                host
            )
        )
        // The same SDK does hand out a controller for a usable descriptor, wired to the form's origin.
        sdk.leadFormScheduler = scheduler
        var origin: String? = null
        sdk.leadFormTransportFactory = { _, o ->
            origin = o
            transport
        }
        val c = sdk.createLeadFormController(
            ctx,
            creative(descriptor(System.currentTimeMillis() + 60_000)),
            LeadFormPresentation.INLINE,
            host
        )
        assertNotNull(c)
        c!!.prepare()
        assertEquals("https://api.tenant.example.invalid", origin)
        val loaded = transport.loads.single()
        assertTrue(loaded.startsWith("$launchUrl#instanceId=$instanceId&channel="))
        assertTrue(Regex("channel=[A-Za-z0-9_-]{32}$").containsMatchIn(loaded))
        assertEquals(LeadFormPresentation.INLINE, c.presentation)
        assertEquals(instanceId, c.formInstanceId)

        // The origin matches what the form's frame reports: no default :443, any other port kept.
        fun originFor(url: String): String? {
            origin = null
            sdk.createLeadFormController(
                ctx,
                creative(
                    InteractiveExperience.LeadGeneration(
                        formId = "form_01KG000000000000000000F001",
                        formInstanceId = instanceId,
                        preparedVersionId = "form_version_01KG000000000000000000V002",
                        expiresAtEpochMillis = System.currentTimeMillis() + 60_000,
                        prefillAttributeKeys = emptyList(),
                        launchUrl = url,
                        preparationToken = token
                    )
                ),
                LeadFormPresentation.INLINE,
                host
            )?.let {
                it.prepare()
                it.dispose()
            }
            return origin
        }
        assertEquals("https://forms.example.invalid", originFor("https://forms.example.invalid:443/x"))
        assertEquals("https://forms.example.invalid:8443", originFor("https://forms.example.invalid:8443/x"))
    }

    @Test
    fun `a device without a secure form view gets no controller`() {
        optedInSdk()
        Admoai.getInstance().secureFormSurfaceAvailable = { false }
        assertNull(
            Admoai.getInstance().createLeadFormController(
                mockk<Context>(relaxed = true),
                creative(descriptor(System.currentTimeMillis() + 60_000)),
                LeadFormPresentation.INLINE,
                host
            )
        )
    }

    @Test
    fun `preparing loads the form hidden and stops before activation`() {
        val c = controller()
        c.prepare()
        assertEquals(LeadFormState.Preparing, c.state.value)
        assertEquals("$launchUrl#instanceId=$instanceId&channel=$channel", transport.loads.single())
        page("bridge-ready")
        page("prepared")
        assertEquals(LeadFormState.Prepared, c.state.value)
        val init = sentOf("initialize").single().getValue("payload").jsonObject
        assertEquals(token, init.getValue("preparationToken").jsonPrimitive.content)
        assertEquals("full_screen", init.getValue("presentation").jsonPrimitive.content)
        assertEquals(listOf("initialize"), sentTypes())
    }

    @Test
    fun `an inline app tells the form it is inline`() {
        val c = controller(LeadFormPresentation.INLINE)
        prepared(c)
        assertEquals(
            "inline",
            sentOf("initialize").single().getValue("payload").jsonObject.getValue("presentation").jsonPrimitive.content
        )
    }

    @Test
    fun `opening a prepared form activates it, prefills and makes it ready to show`() {
        val c = controller()
        prepared(c)
        c.open()
        assertEquals(LeadFormState.Activating, c.state.value)
        assertEquals(listOf("initialize", "activate"), sentTypes())
        page("activated")
        assertEquals(listOf("initialize", "activate", "prefill"), sentTypes())
        assertEquals(
            JsonObject(emptyMap()),
            sentOf("prefill").single().getValue("payload").jsonObject.getValue("values")
        )
        assertEquals(LeadFormState.Activating, c.state.value)
        page("prefill-applied")
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
    }

    @Test
    fun `a form becomes visible only when the app says it is on screen`() {
        val c = controller()
        readyToShow(c)
        assertTrue(sentOf("became_visible").isEmpty())
        c.setVisible(true)
        assertEquals(LeadFormState.Visible, c.state.value)
        c.setVisible(true)
        assertEquals(1, sentOf("became_visible").size)
    }

    @Test
    fun `an app that reports visible early gets visibility once the form is ready`() {
        val c = controller()
        prepared(c)
        c.open()
        c.setVisible(true)
        page("activated")
        assertTrue(sentOf("became_visible").isEmpty())
        page("prefill-applied")
        assertEquals(LeadFormState.Visible, c.state.value)
        assertEquals(1, sentOf("became_visible").size)
    }

    @Test
    fun `tapping before preparation finished opens the form once it is ready`() {
        val c = controller()
        c.prepare()
        c.open()
        assertTrue(sentOf("activate").isEmpty())
        page("bridge-ready")
        assertTrue(sentOf("activate").isEmpty())
        page("prepared")
        assertEquals(1, sentOf("activate").size)
        assertEquals(LeadFormState.Activating, c.state.value)
        assertEquals(1, transport.loads.size)
    }

    @Test
    fun `opening before preparing prepares first and activates without a second load`() {
        val c = controller()
        c.open()
        assertEquals(LeadFormState.Preparing, c.state.value)
        page("bridge-ready")
        page("prepared")
        assertEquals(1, sentOf("activate").size)
        assertEquals(1, transport.loads.size)
    }

    @Test
    fun `preparing or opening twice never creates a second form`() {
        val c = controller()
        c.prepare()
        c.prepare()
        c.open()
        c.open()
        page("bridge-ready")
        page("prepared")
        c.open()
        c.prepare()
        assertEquals(1, transport.loads.size)
        assertEquals(1, factoryCalls)
        assertEquals(1, sentOf("activate").size)
    }

    @Test
    fun `hiding and showing again keeps the same form`() {
        val c = controller()
        visible(c)
        val before = c.view()
        c.setVisible(false)
        c.setVisible(true)
        assertSame(before, c.view())
        assertEquals(1, transport.loads.size)
        assertEquals(
            listOf("became_visible", "became_hidden", "became_visible"),
            sentTypes().filter {
                it.startsWith("became")
            }
        )
        assertEquals(LeadFormState.Visible, c.state.value)
    }

    private fun assertBackSent(expectedCount: Int) {
        val backs = sentOf("back")
        assertEquals(expectedCount, backs.size)
        val fixture = parse(File("$root/app-to-runtime/back.json").readText())
        backs.forEach { assertEquals(fixture, it) }
    }

    @Test
    fun `the system back button is consumed even when the form cannot be told`() {
        val c = controller()
        visible(c)
        transport.failSendOf = "back"
        assertTrue(c.handleBack())
        assertBackSent(0)
        page("submitting")
        page("submitted")
        assertTrue(c.state.value is LeadFormState.Submitted)
        assertTrue(c.handleBack())
        assertBackSent(0)
    }

    @Test
    fun `the system back button goes back inside a visible form`() {
        val c = controller()
        visible(c)
        assertTrue(c.handleBack())
        assertBackSent(1)
        assertTrue(host.closes.isEmpty())
        page("request-close")
        assertEquals(listOf(c), host.closes)
    }

    @Test
    fun `the system back button belongs to the app while the form is not on screen`() {
        val idle = controller()
        assertFalse(idle.handleBack())
        val ready = controller()
        readyToShow(ready)
        assertFalse(ready.handleBack())
        val hidden = controller()
        visible(hidden)
        hidden.setVisible(false)
        assertFalse(hidden.handleBack())
        val gone = controller()
        visible(gone)
        gone.dispose()
        assertFalse(gone.handleBack())
        assertBackSent(0)
        assertTrue(host.closes.isEmpty())
    }

    @Test
    fun `the system back button does nothing during a submission`() {
        val c = controller()
        visible(c)
        page("submitting")
        assertEquals(LeadFormState.Submitting, c.state.value)
        assertTrue(c.handleBack())
        assertBackSent(0)
        assertTrue(host.closes.isEmpty())
    }

    @Test
    fun `the system back button on the confirmation lets the form close itself`() {
        val c = controller()
        visible(c)
        page("submitting")
        page("submitted")
        assertTrue(c.state.value is LeadFormState.Submitted)
        assertTrue(c.handleBack())
        assertBackSent(1)
        assertTrue(host.closes.isEmpty())
    }

    @Test
    fun `a preparation that expired never opens`() {
        val c = controller()
        prepared(c)
        now = expiresAt + 1
        val before = transport.sent.toList()
        c.open()
        assertEquals(LeadFormState.Expired, c.state.value)
        assertEquals(before, transport.sent)

        // Expired before anything loaded: nothing is loaded, nothing is sent.
        val fresh =
            LeadFormController(
                descriptor().formExperience,
                LeadFormPresentation.INLINE,
                host,
                { FakeTransport() },
                { now },
                channel,
                valueProvider = emptyProvider(),
                scheduler = scheduler
            )
        fresh.open()
        assertEquals(LeadFormState.Expired, fresh.state.value)
    }

    @Test
    fun `a retryable preparation failure can be retried in the same view`() {
        val c = controller()
        c.prepare()
        page("bridge-ready")
        page("prepare-failed")
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        c.retry()
        assertEquals(LeadFormState.Preparing, c.state.value)
        assertEquals(listOf("initialize", "retry_prepare"), sentTypes())
        assertEquals(1, transport.loads.size)
        page("prepared")
        assertEquals(LeadFormState.Prepared, c.state.value)
    }

    @Test
    fun `a retryable activation failure retries activation`() {
        val c = controller()
        prepared(c)
        c.open()
        page("prepare-failed")
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        c.retry()
        assertEquals(LeadFormState.Activating, c.state.value)
        assertEquals(listOf("initialize", "activate", "activate"), sentTypes())
        assertEquals(1, transport.loads.size)
    }

    @Test
    fun `a failure that cannot be retried ends the controller`() {
        val c = controller()
        c.prepare()
        page("bridge-ready")
        page("fatal-error")
        assertEquals(LeadFormState.Failed("revoked", false), c.state.value)
        val before = transport.sent.size
        c.retry()
        assertEquals(before, transport.sent.size)
        assertEquals(LeadFormState.Failed("revoked", false), c.state.value)

        // The page says retryable, the contract's catalog says unauthorized is final: final wins.
        val narrowed = controller()
        narrowed.prepare()
        page("bridge-ready")
        pageRaw(
            File("$root/runtime-to-app/prepare-failed.json").readText()
                .replace("\"temporary_failure\"", "\"unauthorized\"")
        )
        assertEquals(LeadFormState.Failed("unauthorized", false), narrowed.state.value)
    }

    @Test
    fun `the form reports a submission in progress and its outcome`() {
        val c = controller()
        visible(c)
        page("submitting")
        assertEquals(LeadFormState.Submitting, c.state.value)
        page("submitted")
        val done = c.state.value as LeadFormState.Submitted
        assertEquals("lead_01KG000000000000000000W001", done.leadId)
        assertEquals("2026-11-12T15:04:05Z", done.submittedAt)
    }

    @Test
    fun `a failed submission keeps the same form for a retry`() {
        val c = controller()
        visible(c)
        val before = c.view()
        page("submitting")
        page("submit-failed")
        assertEquals(LeadFormState.Visible, c.state.value)
        assertSame(before, c.view())
        assertEquals(1, transport.loads.size)
        page("submitting")
        assertEquals(LeadFormState.Submitting, c.state.value)
    }

    @Test
    fun `the form asks to close`() {
        val c = controller()
        visible(c)
        page("request-close")
        assertEquals(listOf(c), host.closes)
    }

    @Test
    fun `the privacy policy link goes to the app, never inside the form`() {
        val c = controller()
        visible(c)
        page("request-external-url")
        assertEquals(
            listOf(LeadFormLinkPurpose.PRIVACY_POLICY to "https://advertiser.example.invalid/privacy"),
            host.links
        )
        assertEquals(1, transport.loads.size)
    }

    @Test
    fun `the website link is refused before a submission`() {
        val c = controller()
        visible(c)
        pageRaw(websiteRequest())
        assertTrue(host.links.isEmpty())
    }

    @Test
    fun `the website link goes to the app after a submission`() {
        val c = controller()
        visible(c)
        page("submitting")
        page("submitted")
        pageRaw(websiteRequest())
        assertEquals(listOf(LeadFormLinkPurpose.WEBSITE_CTA to "https://advertiser.example.invalid/"), host.links)
    }

    @Test
    fun `a page that reloads after activation fails the controller`() {
        val c = controller()
        visible(c)
        page("bridge-ready")
        assertEquals(LeadFormState.Failed("reloaded", false), c.state.value)
        assertEquals(1, sentOf("initialize").size)
    }

    @Test
    fun `a page that reloads before activation is answered with initialize again`() {
        val c = controller()
        prepared(c)
        page("bridge-ready")
        assertEquals(2, sentOf("initialize").size)
        assertEquals(LeadFormState.Preparing, c.state.value)
        page("prepared")
        assertEquals(LeadFormState.Prepared, c.state.value)
    }

    @Test
    fun `disposing ends the form and ignores everything after`() {
        val c = controller()
        visible(c)
        c.dispose()
        assertEquals("dispose", sentTypes().last())
        assertEquals(1, transport.destroyed)
        val sentBefore = transport.sent.size
        // Messages from a callback the page had already queued.
        val stale = transport.firstListener!!
        File("$root/runtime-to-app").listFiles()!!.forEach { stale(it.readText()) }
        stale(websiteRequest())
        c.open()
        c.prepare()
        c.setVisible(false)
        c.retry()
        c.dispose()
        assertEquals(LeadFormState.Disposed, c.state.value)
        assertEquals(sentBefore, transport.sent.size)
        assertEquals(1, transport.destroyed)
        assertEquals(1, transport.loads.size)
        assertTrue(host.closes.isEmpty())
        assertTrue(host.links.isEmpty())
    }

    @Test
    fun `a form that never spoke is disposed without a message`() {
        val c = controller()
        c.prepare()
        c.dispose()
        assertTrue(transport.sent.isEmpty())
        assertEquals(1, transport.destroyed)
    }

    @Test
    fun `a form that tries to leave its page fails`() {
        val c = controller()
        visible(c)
        transport.blocked()
        assertEquals(LeadFormState.Failed("navigation_blocked", false), c.state.value)
        assertEquals(1, transport.destroyed)
        c.retry()
        assertEquals(LeadFormState.Failed("navigation_blocked", false), c.state.value)
        c.dispose()
        assertEquals(LeadFormState.Disposed, c.state.value)
    }

    /** One fresh controller on its own transport per case, so no case inherits another's end state. */
    private fun preparingOn(t: FakeTransport, tap: Boolean = false): LeadFormController {
        val c = controller(on = t)
        if (tap) c.open() else c.prepare()
        assertEquals(LeadFormState.Preparing, c.state.value)
        return c
    }

    @Test
    fun `a form page that is not available fails and cannot be retried`() {
        for (status in listOf(404, 403, 400, 410)) {
            val t = FakeTransport()
            val c = preparingOn(t, tap = status == 410)
            t.loadFailed(status)
            assertEquals("$status", LeadFormState.Failed("form_not_available", false), c.state.value)
            assertEquals("$status", 1, t.destroyed)
            c.retry()
            assertEquals("$status", LeadFormState.Failed("form_not_available", false), c.state.value)
            assertEquals("$status", 1, t.loads.size)
        }
    }

    @Test
    fun `a form page that fails for now can be loaded again in the same view`() {
        // A server error on a tapped form: the retry loads the same page again and the tap still opens it.
        val t = FakeTransport()
        val server = preparingOn(t, tap = true)
        t.loadFailed(500)
        assertEquals(LeadFormState.Failed("temporary_failure", true), server.state.value)
        assertEquals("the view is kept for the retry", 0, t.destroyed)
        server.retry()
        assertEquals(LeadFormState.Preparing, server.state.value)
        assertEquals(2, t.loads.size)
        assertEquals(t.loads.first(), t.loads.last())
        t.listener(File("$root/runtime-to-app/bridge-ready.json").readText())
        t.listener(File("$root/runtime-to-app/prepared.json").readText())
        assertEquals(LeadFormState.Activating, server.state.value)

        // Rate limited (429), timed out (408), unreachable (null) and a 503 are passing conditions.
        for (status in listOf(429, 408, 503, null)) {
            val other = FakeTransport()
            val c = preparingOn(other)
            other.loadFailed(status)
            assertEquals("$status", LeadFormState.Failed("temporary_failure", true), c.state.value)
            assertEquals("$status", 0, other.destroyed)
            c.retry()
            assertEquals("$status", LeadFormState.Preparing, c.state.value)
            assertEquals("$status", 2, other.loads.size)
        }
    }

    @Test
    fun `a page failure reported after the form's bridge is up does not end the form`() {
        val c = controller()
        prepared(c)
        transport.loadFailed(500)
        assertEquals(LeadFormState.Prepared, c.state.value)
        transport.loadFailed(404)
        assertEquals(LeadFormState.Prepared, c.state.value)
        assertEquals(0, transport.destroyed)
    }

    @Test
    fun `a page failure reported after the app disposed the controller changes nothing`() {
        val c = controller()
        c.prepare()
        c.dispose()
        transport.loadFailed(404)
        assertEquals(LeadFormState.Disposed, c.state.value)
        transport.loadFailed(500)
        assertEquals(LeadFormState.Disposed, c.state.value)
    }

    /** Runs [onState] inline, on the thread that publishes each state, as a main-thread collector does. */
    private fun collectInline(c: LeadFormController, onState: (LeadFormState) -> Unit): Job =
        CoroutineScope(Dispatchers.Unconfined).launch { c.state.collect { onState(it) } }

    @Test
    fun `a tap that was queued while preparing opens the form once, even if the app opens it at the same moment`() {
        val c = controller()
        c.prepare()
        c.open()
        val job = collectInline(c) { if (it == LeadFormState.Prepared) c.open() }
        page("bridge-ready")
        page("prepared")
        job.cancel()
        assertEquals(1, sentOf("activate").size)
        assertEquals(LeadFormState.Activating, c.state.value)
    }

    @Test
    fun `an app that disposes the form while its page reloads leaves it disposed`() {
        val c = controller()
        c.prepare()
        page("bridge-ready")
        page("prepared")
        val job = collectInline(c) { if (it == LeadFormState.Preparing) c.dispose() }
        page("bridge-ready")
        job.cancel()
        assertEquals(LeadFormState.Disposed, c.state.value)
        assertEquals(1, sentOf("initialize").size)
    }

    @Test
    fun `a tap queued before the preparation expired does not activate it afterwards`() {
        val c = controller()
        c.prepare()
        c.open()
        page("bridge-ready")
        now = expiresAt + 1
        page("prepared")
        assertEquals(LeadFormState.Expired, c.state.value)
        assertTrue(sentOf("activate").isEmpty())

        // Before the deadline the same tap activates normally.
        now = 0
        val t = FakeTransport()
        val live = controller(on = t)
        live.prepare()
        live.open()
        t.listener(File("$root/runtime-to-app/bridge-ready.json").readText())
        t.listener(File("$root/runtime-to-app/prepared.json").readText())
        assertEquals(LeadFormState.Activating, live.state.value)
        assertEquals(1, t.sent.count { it.contains("\"activate\"") })
    }

    @Test
    fun `retrying an activation after the preparation expired does not activate it`() {
        val c = controller()
        prepared(c)
        c.open()
        page("prepare-failed")
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        now = expiresAt + 1
        c.retry()
        assertEquals(LeadFormState.Expired, c.state.value)
        assertEquals(1, sentOf("activate").size)
    }

    @Test
    fun `a prefill that cannot be sent fails the form instead of leaving it opening forever`() {
        val c = controller()
        prepared(c)
        c.open()
        transport.failSendOf = "prefill"
        page("activated")
        assertEquals(LeadFormState.Failed("bridge_error", false), c.state.value)
        assertTrue(sentOf("prefill").isEmpty())
        c.retry()
        assertEquals(LeadFormState.Failed("bridge_error", false), c.state.value)
    }

    @Test
    fun `a form shown at the moment it is ready is told it is visible once`() {
        val c = controller()
        prepared(c)
        c.open()
        page("activated")
        val job = collectInline(c) { if (it == LeadFormState.ReadyToShow) c.setVisible(true) }
        page("prefill-applied")
        job.cancel()
        assertEquals(LeadFormState.Visible, c.state.value)
        assertEquals(1, sentOf("became_visible").size)
    }

    @Test
    fun `a renderer that is gone fails the controller`() {
        val c = controller()
        visible(c)
        transport.gone()
        assertEquals(LeadFormState.Failed("renderer_gone", false), c.state.value)
        assertEquals(1, transport.destroyed)
        c.dispose()
        assertEquals(LeadFormState.Disposed, c.state.value)
        assertEquals(listOf("became_visible").size, sentOf("became_visible").size)
        assertTrue(sentOf("dispose").isEmpty())
    }

    @Test
    fun `a refused message is logged by reason only`() {
        val c = controller()
        c.prepare()
        pageRaw("""{"type":"bridge_ready","payload":"alex.secret@example.invalid"}""")
        assertEquals(1, logs.size)
        assertTrue(logs.single().contains("bad_envelope"))
        assertTrue(logs.none { it.contains("alex") })
        assertEquals(LeadFormState.Preparing, c.state.value)
    }

    @Test
    fun `the controller's description never shows the preparation token`() {
        val c = controller()
        prepared(c)
        c.open()
        val shown = listOf(c.toString(), c.state.value.toString(), LeadFormState.Failed("x", false).toString())
        shown.forEach { assertTrue(it, !it.contains(token) && !it.contains(launchUrl)) }
        assertEquals(
            "LeadFormController(formInstanceId=$instanceId, presentation=FULL_SCREEN, state=Activating)",
            c.toString()
        )
    }

    @Test
    fun `each form event activation authorized is reported once`() {
        val c = controller()
        visible(c)
        pageRaw(LeadFormFixtures.eventMessage("form_open"))
        pageRaw(LeadFormFixtures.eventMessage("form_open"))
        pageRaw(LeadFormFixtures.eventMessage("form_start"))
        assertEquals(listOf(LeadFormFixtures.eventUrl("form_open"), LeadFormFixtures.eventUrl("form_start")), fired)
    }

    @Test
    fun `an event activation did not authorize is not reported`() {
        val c = controller()
        prepared(c)
        c.open()
        pageRaw(LeadFormFixtures.activated(events = listOf("form_open")))
        page("prefill-applied")
        c.setVisible(true)
        pageRaw(LeadFormFixtures.eventMessage("form_start"))
        assertTrue(fired.isEmpty())
        pageRaw(LeadFormFixtures.eventMessage("form_open"))
        assertEquals(listOf(LeadFormFixtures.eventUrl("form_open")), fired)
    }

    @Test
    fun `the creative's click is never fired by the form`() {
        val impression = "https://track.example.invalid/creative/impression"
        val click = "https://track.example.invalid/creative/click"
        val beacons = mutableListOf<String>()
        optedInSdk()
        val sdk = Admoai.getInstance()
        sdk.apiService = mockk(relaxed = true)
        sdk.beaconObserver = { beacons += it }
        sdk.leadFormScheduler = scheduler
        sdk.leadFormTransportFactory = { _, _ -> transport }
        val c = sdk.createLeadFormController(
            mockk<Context>(relaxed = true),
            Creative(
                tracking = com.admoai.sdk.model.response.TrackingInfo(
                    impressions = listOf(com.admoai.sdk.model.response.TrackingDetail("default", impression)),
                    clicks = listOf(com.admoai.sdk.model.response.TrackingDetail("default", click))
                ),
                interactiveExperience = descriptor(System.currentTimeMillis() + 60_000)
            ),
            LeadFormPresentation.FULL_SCREEN,
            host
        )!!
        visible(c)
        pageRaw(LeadFormFixtures.eventMessage("form_open"))
        pageRaw(LeadFormFixtures.eventMessage("form_start"))
        page("submitting")
        page("submitted")
        pageRaw(websiteRequest())
        pageRaw(LeadFormFixtures.eventMessage("website_cta_click"))
        assertEquals(
            listOf(
                LeadFormFixtures.eventUrl("form_open"),
                LeadFormFixtures.eventUrl("form_start"),
                LeadFormFixtures.eventUrl("website_cta_click")
            ),
            beacons
        )
        assertTrue(beacons.none { it == impression || it == click })
    }

    // --- SDK fix round (2026-12-01) ---------------------------------------------------------------

    private fun event(name: String): String {
        val base = parse(File("$root/runtime-to-app/event.json").readText())
        return JsonObject(base + ("payload" to JsonObject(mapOf("name" to JsonPrimitive(name))))).toString()
    }

    @Test
    fun `a page that never says it is ready fails for now and a retry loads it again`() {
        val c = controller()
        c.prepare()
        scheduler.advance(BridgeContract.bridgeReadyTimeoutMs)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)

        c.retry()
        assertEquals(LeadFormState.Preparing, c.state.value)
        assertEquals(2, transport.loads.size)
        assertEquals(transport.loads[0], transport.loads[1])
        assertEquals(1, factoryCalls)
        page("bridge-ready")
        page("prepared")
        assertEquals(LeadFormState.Prepared, c.state.value)
    }

    @Test
    fun `a form that never answers a step fails for now and keeps the viewer's tap`() {
        val c = controller()
        prepared(c)
        c.open()
        assertEquals(LeadFormState.Activating, c.state.value)
        scheduler.advance(BridgeContract.activatedTimeoutMs - 1)
        assertEquals(LeadFormState.Activating, c.state.value)
        scheduler.advance(1)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)

        c.retry()
        page("bridge-ready")
        page("prepared")
        assertEquals(LeadFormState.Activating, c.state.value)
        assertEquals(2, sentOf("activate").size)
        // The reload is the SDK's own: the page's second bridge_ready after activation is not a "reload" failure.
        page("activated")
        page("prefill-applied")
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
    }

    @Test
    fun `a prefill the form never applies fails for now`() {
        val c = controller()
        prepared(c)
        c.open()
        page("activated")
        assertEquals(1, sentOf("prefill").size)
        scheduler.advance(BridgeContract.prefillAppliedTimeoutMs)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
    }

    @Test
    fun `a tap after a failure that can be retried retries and opens the form`() {
        val c = controller()
        c.prepare()
        page("bridge-ready")
        page("prepare-failed")
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)

        c.open()
        assertEquals(LeadFormState.Preparing, c.state.value)
        assertEquals(1, sentOf("retry_prepare").size)
        page("prepared")
        assertEquals(LeadFormState.Activating, c.state.value)
        assertEquals(1, sentOf("activate").size)
    }

    @Test
    fun `a form that recovers by itself after a failure is followed`() {
        val c = controller()
        prepared(c)
        c.open()
        page("prepare-failed")
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        page("activated")
        assertEquals(1, sentOf("prefill").size)
        page("prefill-applied")
        assertEquals(LeadFormState.ReadyToShow, c.state.value)

        val other = FakeTransport()
        val c2 = controller(on = other)
        c2.prepare()
        other.page("bridge-ready")
        other.page("prepare-failed")
        other.page("prepared")
        assertEquals(LeadFormState.Prepared, c2.state.value)
    }

    @Test
    fun `a page whose bridge the SDK cannot speak ends the form`() {
        val c = controller()
        c.prepare()
        pageRaw(File("$root/invalid/runtime-to-app/unknown-bridge-version.json").readText())
        assertEquals(LeadFormState.Failed("bridge_error", false), c.state.value)
        assertEquals(1, transport.destroyed)
        // No deadline runs for a form that ended.
        scheduler.advance(BridgeContract.bridgeReadyTimeoutMs * 2)
        assertEquals(LeadFormState.Failed("bridge_error", false), c.state.value)
    }

    @Test
    fun `a renderer lost before activation can be retried in a fresh view and keeps the tap`() {
        val c = controller()
        prepared(c)
        c.open()
        transport.gone()
        assertEquals(LeadFormState.Failed("renderer_gone", true), c.state.value)
        assertEquals(0, transport.destroyed)

        c.retry()
        assertEquals(1, transport.renewed)
        assertEquals(2, transport.loads.size)
        assertEquals(LeadFormState.Preparing, c.state.value)
        page("bridge-ready")
        page("prepared")
        assertEquals(LeadFormState.Activating, c.state.value)
    }

    @Test
    fun `a form view that cannot be created ends the form without crashing the app`() {
        val blank = mockk<View>(relaxed = true)
        val c = LeadFormController(
            descriptor = descriptor().formExperience,
            presentation = LeadFormPresentation.INLINE,
            host = host,
            transportFactory = { throw RuntimeException("WebView provider missing") },
            clock = { now },
            channel = channel,
            valueProvider = emptyProvider(),
            scheduler = scheduler,
            blankView = { blank }
        )
        c.prepare()
        assertEquals(LeadFormState.Failed("surface_unavailable", false), c.state.value)
        assertSame(blank, c.view())
        c.open()
        c.retry()
        assertEquals(LeadFormState.Failed("surface_unavailable", false), c.state.value)
    }

    @Test
    fun `the website click is reported only when the website link was handed to the app`() {
        val c = controller()
        visible(c)
        val websiteClick = LeadFormFixtures.eventUrl("website_cta_click")

        // A form reopened on its confirmation sends no `submitted` in this session.
        pageRaw(websiteRequest())
        pageRaw(event("website_cta_click"))
        assertTrue(host.links.isEmpty())
        assertFalse(websiteClick in fired)

        page("submitting")
        page("submitted")
        pageRaw(websiteRequest())
        pageRaw(event("website_cta_click"))
        pageRaw(event("website_cta_click"))
        assertEquals(listOf(LeadFormLinkPurpose.WEBSITE_CTA), host.links.map { it.first })
        assertEquals(1, fired.count { it == websiteClick })
    }

    @Test
    fun `a device clock set wrong neither expires a fresh form nor keeps an old one`() {
        var monotonic = 10_000L
        val d = descriptor(expires = 1_000_000L).also { it.deadlineElapsedRealtimeMillis = 50_000L }
        now = 5_000_000L // the device clock is far past expiresAt
        val c = LeadFormController(
            descriptor = d.formExperience,
            presentation = LeadFormPresentation.INLINE,
            host = host,
            transportFactory = { transport },
            clock = { now },
            channel = channel,
            valueProvider = emptyProvider(),
            scheduler = scheduler,
            elapsedRealtime = { monotonic }
        )
        c.prepare()
        assertEquals(LeadFormState.Preparing, c.state.value)
        assertEquals(1, transport.loads.size)

        now = 0L // and a clock far behind keeps nothing open past the server's deadline
        monotonic = 50_000L
        c.open()
        assertEquals(LeadFormState.Expired, c.state.value)
    }

    @Test
    fun `a form that expires releases its view`() {
        val c = controller()
        prepared(c)
        now = expiresAt
        c.open()
        assertEquals(LeadFormState.Expired, c.state.value)
        assertEquals(1, transport.destroyed)
        assertTrue(sentOf("activate").isEmpty())
    }

    @Test
    fun `a form event is tried again when the network fails`() = runTest(StandardTestDispatcher()) {
        Admoai.initialize(SDKConfig(baseUrl = "https://test.admoai.com", apiVersion = "2025-11-01"))
        val sdk = Admoai.getInstance()
        sdk.sdkScope = this
        val warnings = mutableListOf<String>()
        sdk.logSink = { message, _, _ -> warnings += message }
        val api = mockk<AdMoaiApiService>(relaxed = true)
        sdk.apiService = api
        val failing = "https://track.example.invalid/failing"
        val refused = "https://track.example.invalid/refused"
        coEvery { api.fireTrackingUrl(failing) } returns flow { throw AdMoaiNetworkException("down", statusCode = 503) }
        coEvery { api.fireTrackingUrl(refused) } returns flow { throw AdMoaiNetworkException("gone", statusCode = 404) }

        sdk.fireFormEvent(failing)
        runCurrent()
        coVerify(exactly = 1) { api.fireTrackingUrl(failing) }
        // The second attempt waits the full second, the third two more seconds.
        advanceTimeBy(999)
        runCurrent()
        coVerify(exactly = 1) { api.fireTrackingUrl(failing) }
        advanceTimeBy(1)
        runCurrent()
        coVerify(exactly = 2) { api.fireTrackingUrl(failing) }
        advanceTimeBy(1_999)
        runCurrent()
        coVerify(exactly = 2) { api.fireTrackingUrl(failing) }
        advanceTimeBy(1)
        runCurrent()
        coVerify(exactly = 3) { api.fireTrackingUrl(failing) }
        advanceUntilIdle()
        coVerify(exactly = 3) { api.fireTrackingUrl(failing) }
        // One warning, and never the URL.
        assertEquals(1, warnings.count { it.contains("not delivered") })
        assertFalse(warnings.any { it.contains("track.example") })

        sdk.fireFormEvent(refused)
        advanceUntilIdle()
        coVerify(exactly = 1) { api.fireTrackingUrl(refused) }
    }

    @Test
    fun `a page that becomes ready after its deadline is followed`() {
        val c = controller()
        c.prepare()
        scheduler.advance(BridgeContract.bridgeReadyTimeoutMs)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        page("bridge-ready")
        assertEquals(LeadFormState.Preparing, c.state.value)
        page("prepared")
        assertEquals(LeadFormState.Prepared, c.state.value)
        assertEquals(1, transport.loads.size) // no reload was needed
    }

    @Test
    fun `a page that restarts after a failed preparation keeps the viewer's tap`() {
        val c = controller()
        c.prepare()
        page("bridge-ready")
        c.open() // the viewer tapped while the form was preparing
        page("prepare-failed")
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        page("bridge-ready") // the page started again by itself
        page("prepared")
        assertEquals(LeadFormState.Activating, c.state.value)
        assertEquals(1, sentOf("activate").size)
    }

    @Test
    fun `the form keeps handing out the same view after it ended`() {
        val c = controller()
        val held = c.view()
        c.prepare()
        page("bridge-ready")
        page("fatal-error")
        assertTrue(LeadFormState.Disposed != c.state.value && c.state.value is LeadFormState.Failed)
        assertSame(held, c.view())
        assertEquals(1, factoryCalls)
    }

    @Test
    fun `a website click reported before its link is counted once the link is handed over`() {
        val c = controller()
        visible(c)
        page("submitting")
        page("submitted")
        val websiteClick = LeadFormFixtures.eventUrl("website_cta_click")
        pageRaw(event("website_cta_click"))
        assertFalse(websiteClick in fired)
        pageRaw(websiteRequest())
        assertEquals(listOf(LeadFormLinkPurpose.WEBSITE_CTA), host.links.map { it.first })
        assertEquals(1, fired.count { it == websiteClick })
        pageRaw(event("website_cta_click"))
        assertEquals(1, fired.count { it == websiteClick })
    }

    private class FakeForeground : LeadFormForeground {
        override var isForeground = true
        private val listeners = mutableListOf<(Boolean) -> Unit>()

        override fun observe(listener: (Boolean) -> Unit): () -> Unit {
            listeners += listener
            return { listeners -= listener }
        }

        fun set(value: Boolean) {
            isForeground = value
            listeners.toList().forEach { it(value) }
        }
    }

    @Test
    fun `a deadline does not run while the app is in the background`() {
        val fg = FakeForeground()
        val c = LeadFormController(
            descriptor = descriptor().formExperience,
            presentation = LeadFormPresentation.FULL_SCREEN,
            host = host,
            transportFactory = { transport },
            clock = { now },
            channel = channel,
            valueProvider = emptyProvider(),
            scheduler = scheduler,
            foreground = fg
        )
        c.prepare()
        scheduler.advance(5_000)
        fg.set(false)
        scheduler.advance(BridgeContract.bridgeReadyTimeoutMs * 3)
        assertEquals(LeadFormState.Preparing, c.state.value)
        fg.set(true)
        scheduler.advance(BridgeContract.bridgeReadyTimeoutMs - 5_000 - 1)
        assertEquals(LeadFormState.Preparing, c.state.value)
        scheduler.advance(1)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
    }

    @Test
    fun `a refused message the form waits for ends the form`() {
        val c = controller()
        c.prepare()
        page("bridge-ready")
        val prepared = parse(File("$root/runtime-to-app/prepared.json").readText())
        pageRaw(JsonObject(prepared + ("payload" to JsonObject(emptyMap()))).toString())
        assertEquals(LeadFormState.Failed("bridge_error", false), c.state.value)
        assertEquals(1, transport.destroyed)
    }

    @Test
    fun `a ready form the app never shows fails for now and a retry shows it again`() {
        val c = controller()
        readyToShow(c)
        scheduler.advance(29_999)
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
        scheduler.advance(1)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        c.retry()
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
        assertEquals(1, transport.loads.size) // the live page, not a reload
        c.setVisible(true)
        assertEquals(LeadFormState.Visible, c.state.value)
        assertEquals(1, sentOf("became_visible").size)
    }

    @Test
    fun `a form the app shows while it loads becomes visible as soon as it is ready`() {
        val c = controller()
        prepared(c)
        c.open()
        c.setVisible(true) // the view is on screen under the app's loading UI
        assertEquals(LeadFormState.Activating, c.state.value)
        assertTrue(sentOf("became_visible").isEmpty())
        page("activated")
        page("prefill-applied")
        assertEquals(LeadFormState.Visible, c.state.value)
        scheduler.advance(60_000)
        assertEquals(LeadFormState.Visible, c.state.value)
    }

    @Test
    fun `a form that never answers its preparation fails for now`() {
        val c = controller()
        c.prepare()
        page("bridge-ready")
        scheduler.advance(BridgeContract.preparedTimeoutMs - 1)
        assertEquals(LeadFormState.Preparing, c.state.value)
        scheduler.advance(1)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
    }

    @Test
    fun `a deadline does nothing once its step answered or the form was disposed`() {
        val c = controller()
        prepared(c)
        val other = FakeTransport()
        val gone = controller(on = other)
        gone.prepare()
        gone.dispose()
        scheduler.advance(10 * 60_000L)
        assertEquals(LeadFormState.Prepared, c.state.value)
        assertEquals(LeadFormState.Disposed, gone.state.value)
    }

    @Test
    fun `a form view that cannot be created again on a retry ends the form`() {
        val failing = object : BridgeTransport by transport {
            var loadsSeen = 0
            override fun load(url: String) {
                if (++loadsSeen > 1) throw RuntimeException("WebView provider updating")
                transport.load(url)
            }
        }
        var gaveUp = 0
        val c = LeadFormController(
            descriptor = descriptor().formExperience,
            presentation = LeadFormPresentation.FULL_SCREEN,
            host = host,
            transportFactory = { failing },
            clock = { now },
            channel = channel,
            valueProvider = emptyProvider(),
            scheduler = scheduler,
            onSurfaceUnavailable = { gaveUp++ }
        )
        c.prepare()
        transport.loadFailed(503)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        c.retry() // must not throw
        assertEquals(LeadFormState.Failed("surface_unavailable", false), c.state.value)
        assertEquals(1, gaveUp)
        scheduler.advance(BridgeContract.bridgeReadyTimeoutMs * 2)
        assertEquals(LeadFormState.Failed("surface_unavailable", false), c.state.value)
    }

    @Test
    fun `a controller from the SDK counts only foreground time`() {
        optedInSdk()
        val sdk = Admoai.getInstance()
        val fg = FakeForeground()
        sdk.leadFormForeground = fg
        sdk.leadFormScheduler = scheduler
        sdk.leadFormTransportFactory = { _, _ -> transport }
        fg.set(false)
        val c = sdk.createLeadFormController(
            mockk(relaxed = true),
            creative(descriptor(System.currentTimeMillis() + 60_000)),
            LeadFormPresentation.INLINE,
            host
        )!!
        c.prepare()
        scheduler.advance(BridgeContract.bridgeReadyTimeoutMs * 3)
        assertEquals(LeadFormState.Preparing, c.state.value)
        fg.set(true)
        scheduler.advance(BridgeContract.bridgeReadyTimeoutMs)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
    }

    @Test
    fun `a device that cannot create the form view turns Lead Generation off and says so`() {
        optedInSdk()
        val sdk = Admoai.getInstance()
        val warnings = mutableListOf<String>()
        sdk.logSink = { message, level, _ -> if (level == LogLevel.WARNING) warnings += message }
        sdk.leadFormScheduler = scheduler
        sdk.leadFormTransportFactory = { _, _ -> throw RuntimeException("WebView provider missing") }
        val usable = creative(descriptor(System.currentTimeMillis() + 60_000))
        val c = sdk.createLeadFormController(mockk(relaxed = true), usable, LeadFormPresentation.INLINE, host)!!
        assertTrue(sdk.interactiveExperiencesEnabled)
        val before = sdk.getHttpRequestData(sdk.createRequestBuilder().addPlacement("p").build()).body.orEmpty()
        assertTrue(before.contains("interactiveExperience"))
        c.prepare()
        assertEquals(LeadFormState.Failed("surface_unavailable", false), c.state.value)
        assertEquals(1, warnings.count { it.contains("off until the app restarts") })
        assertFalse(sdk.interactiveExperiencesEnabled)
        assertNull(sdk.createLeadFormController(mockk(relaxed = true), usable, LeadFormPresentation.INLINE, host))
        val body = sdk.getHttpRequestData(sdk.createRequestBuilder().addPlacement("p").build()).body.orEmpty()
        assertFalse(body.contains("interactiveExperience"))
    }

    @Test
    fun `a form view created off the main thread ends only that form`() {
        var marked = 0
        val c = LeadFormController(
            descriptor = descriptor().formExperience,
            presentation = LeadFormPresentation.INLINE,
            host = host,
            transportFactory = { throw IllegalStateException("WebView must be created on the main thread") },
            clock = { now },
            channel = channel,
            valueProvider = emptyProvider(),
            scheduler = scheduler,
            onSurfaceUnavailable = { marked++ },
            isMainThread = { false }
        )
        c.prepare()
        assertEquals(LeadFormState.Failed("surface_unavailable", false), c.state.value)
        assertEquals(0, marked)
    }

    @Test
    fun `a ready form whose visibility cannot be told to it is still bounded`() {
        val c = controller()
        prepared(c)
        c.open()
        c.setVisible(true)
        transport.failSendOf = "became_visible"
        page("activated")
        page("prefill-applied")
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
        scheduler.advance(30_000)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
    }

    @Test
    fun `a tap on a ready form that timed out unseen shows it, even after the preparation deadline`() {
        val c = controller()
        readyToShow(c)
        scheduler.advance(30_000)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        now = expiresAt + 1
        c.open()
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
        assertEquals(1, transport.loads.size)
    }

    @Test
    fun `a ready form that waits off screen is shown when it comes back, not failed`() {
        val c = controller()
        readyToShow(c)
        scheduler.advance(10_000)
        transport.moveOnScreen(false) // scrolled away before it was shown
        scheduler.advance(10 * 60_000L)
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
        transport.moveOnScreen(true)
        scheduler.advance(19_999)
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
        c.setVisible(true) // the app reports it on screen: shown, no retry needed
        assertEquals(LeadFormState.Visible, c.state.value)

        // A real failure is not hidden by the view moving: its retry offer stays.
        val other = FakeTransport()
        val failed = controller(on = other)
        failed.prepare()
        other.loadFailed(503)
        other.moveOnScreen(false)
        other.moveOnScreen(true)
        assertEquals(LeadFormState.Failed("temporary_failure", true), failed.state.value)
    }
}
