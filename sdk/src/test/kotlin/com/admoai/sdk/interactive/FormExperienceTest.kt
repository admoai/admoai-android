package com.admoai.sdk.interactive

import android.content.Context
import com.admoai.sdk.Admoai
import com.admoai.sdk.config.SDKConfig
import com.admoai.sdk.model.response.AdData
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.DecisionResponse
import com.admoai.sdk.model.response.InteractiveExperience
import io.mockk.mockk
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The scenarios of `src/main/kotlin/com/admoai/sdk/interactive/FormExperience.feature`, one test per
 * scenario, named after it.
 */
class FormExperienceTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
        coerceInputValues = true
    }

    private val contractDescriptor: JsonObject = json.parseToJsonElement(
        File("src/test/resources/interactive-experience-contract/decision/creative-descriptor.json").readText()
    ).jsonObject.getValue("interactiveExperience").jsonObject

    // The contract pack's own survey descriptor (adhub F2), vendored verbatim.
    private val surveyDescriptor: JsonObject = json.parseToJsonElement(
        File(
            "src/test/resources/interactive-experience-contract/decision/creative-descriptor-preference-collector.json"
        ).readText()
    ).jsonObject.getValue("interactiveExperience").jsonObject

    private val ordinary = buildJsonObject { put("delivery", "json") }

    @Before
    fun setUp() {
        Admoai.resetForTesting()
    }

    @After
    fun tearDown() {
        Admoai.resetForTesting()
    }

    private fun creativeJson(descriptor: JsonObject) = buildJsonObject { put("interactiveExperience", descriptor) }

    private fun responseJson(vararg creatives: JsonObject) = buildJsonObject {
        put("success", true)
        put(
            "data",
            buildJsonArray {
                add(
                    buildJsonObject {
                        put("placement", "home_feed")
                        put("creatives", buildJsonArray { creatives.forEach { add(it) } })
                    }
                )
            }
        )
    }.toString()

    private fun decode(body: String): List<Creative> =
        json.decodeFromString<DecisionResponse>(body).data!!.first().creatives

    private fun surveyWith(change: JsonObject.() -> Map<String, kotlinx.serialization.json.JsonElement>) =
        JsonObject(surveyDescriptor.change())

    private fun decodeSurvey(descriptor: JsonObject = surveyDescriptor) =
        decode(responseJson(creativeJson(descriptor))).single()

    @Test
    fun `every scenario has a test`() {
        val feature = File("src/main/kotlin/com/admoai/sdk/interactive/FormExperience.feature")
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
    fun `a survey reads as unsupported through the closed type and as a survey through the general accessor`() {
        val creative = decodeSurvey()
        val experience = creative.interactiveExperience as InteractiveExperience.Unsupported
        assertEquals("preference_collector", experience.type)
        val form = creative.formExperience!!
        assertEquals(FormExperienceType.PREFERENCE_COLLECTOR, form.type)
        assertEquals("form_01KG000000000000000000F101", form.formId)
        assertEquals("form_instance_01KG000000000000000000N001", form.formInstanceId)
        assertEquals("form_version_01KG000000000000000000V101", form.preparedVersionId)
        assertEquals(1_794_496_500_000L, form.expiresAtEpochMillis) // 2026-11-12T15:15:00Z
    }

    @Test
    fun `a Lead Generation creative reads exactly as before, and the same through the general accessor`() {
        val creative = decodeSurvey(contractDescriptor)
        val lead = creative.interactiveExperience as InteractiveExperience.LeadGeneration
        assertEquals("form_01KG000000000000000000F001", lead.formId)
        assertEquals(listOf(StandardAttributeKey.FULL_NAME, StandardAttributeKey.EMAIL), lead.prefillAttributeKeys)
        val form = creative.formExperience!!
        assertEquals(FormExperienceType.LEAD_GENERATION, form.type)
        assertEquals(lead.formId, form.formId)
        assertEquals(lead.formInstanceId, form.formInstanceId)
        assertEquals(lead.preparedVersionId, form.preparedVersionId)
        assertEquals(lead.expiresAtEpochMillis, form.expiresAtEpochMillis)
    }

    @Test
    fun `a malformed survey is unusable and the rest of the response still decodes`() {
        val defects: Map<String, JsonObject> = mapOf(
            "has no preparation token" to surveyWith { filterKeys { it != "preparationToken" } },
            "has a launch URL that is not HTTPS" to
                surveyWith { plus("launchUrl" to JsonPrimitive("http://api.tenant.example.invalid/x")) },
            "has an expiry that is not a timestamp" to surveyWith { plus("expiresAt" to JsonPrimitive("soon")) },
            "has a blank form session id" to surveyWith { plus("formInstanceId" to JsonPrimitive("  ")) }
        )
        assertEquals(4, defects.size)
        defects.forEach { (defect, descriptor) ->
            val creatives = decode(responseJson(creativeJson(descriptor), ordinary))
            assertEquals(defect, 2, creatives.size)
            val survey = creatives[0]
            val experience = survey.interactiveExperience as InteractiveExperience.Unsupported
            assertEquals(defect, "preference_collector", experience.type)
            assertNull(defect, survey.formExperience)
            assertEquals(defect, "json", creatives[1].delivery)
            assertNull(defect, creatives[1].interactiveExperience)
        }
    }

    @Test
    fun `a form type this SDK does not know never throws and opens nothing`() {
        val creative = decodeSurvey(surveyWith { plus("type" to JsonPrimitive("quiz_v9")) })
        assertEquals("quiz_v9", (creative.interactiveExperience as InteractiveExperience.Unsupported).type)
        assertNull(creative.formExperience)
    }

    @Test
    fun `a survey carries no prefill keys even when the response lists some`() {
        val keys = contractDescriptor.getValue("prefillAttributeKeys")
        val withKeys = surveyWith { plus("prefillAttributeKeys" to keys) }
        val creative = decodeSurvey(withKeys)
        assertEquals(FormExperienceType.PREFERENCE_COLLECTOR, creative.formExperience!!.type)
        // The app is asked for no value: the survey is not a Lead Generation descriptor, so no key reaches it.
        assertTrue(creative.interactiveExperience !is InteractiveExperience.LeadGeneration)
        assertEquals(decodeSurvey().formExperience, creative.formExperience)
    }

    @Test
    fun `two survey creatives in one response keep their own survey sessions`() {
        val other = surveyWith { plus("formInstanceId" to JsonPrimitive("form_instance_01KG000000000000000000N002")) }
        val creatives = decode(responseJson(creativeJson(surveyDescriptor), creativeJson(other)))
        assertEquals("form_instance_01KG000000000000000000N001", creatives[0].formExperience!!.formInstanceId)
        assertEquals("form_instance_01KG000000000000000000N002", creatives[1].formExperience!!.formInstanceId)
    }

    @Test
    fun `a survey creative the app stores and reads back is the same survey`() {
        val creative = decodeSurvey()
        val stored = json.encodeToString(Creative.serializer(), creative)
        val back = json.decodeFromString(Creative.serializer(), stored)
        assertNotNull(back.formExperience)
        assertEquals(creative.formExperience, back.formExperience)
        assertEquals(creative.interactiveExperience, back.interactiveExperience)
    }

    @Test
    fun `a survey's opening deadline is put on the monotonic clock when the response arrives`() {
        val response = json.decodeFromString<DecisionResponse>(responseJson(creativeJson(surveyDescriptor)))
        val form = response.data!!.first().creatives.first().formExperience!!
        val serverNow = form.expiresAtEpochMillis - 15 * 60_000L
        val header = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("GMT") }
            .format(java.util.Date(serverNow))
        LeadFormDeadlines.stamp(response, header) { 5_000L }
        assertEquals(5_000L + 15 * 60_000L, form.deadlineElapsedRealtimeMillis)
    }

    @Test
    fun `the Lead Generation entry point never opens a survey`() {
        Admoai.initialize(
            SDKConfig(baseUrl = "https://test.admoai.com", apiVersion = "2025-11-01", networkClientEngine = null)
        )
        val sdk = Admoai.getInstance()
        sdk.secureFormSurfaceAvailable = { true }
        sdk.enableInteractiveExperiences(
            object : LeadFormValueProvider {
                override fun availableKeys(): Set<StandardAttributeKey> = emptySet()

                override fun lookUpValues(keys: Set<StandardAttributeKey>, completion: LeadFormValues) =
                    completion.complete(emptyMap())
            }
        )
        sdk.enablePreferenceCollector()
        val host = object : LeadFormHost {
            override fun onRequestClose(controller: LeadFormController) = Unit

            override fun onOpenExternalLink(controller: LeadFormController, purpose: LeadFormLinkPurpose, url: String) =
                Unit
        }
        val controller = sdk.createLeadFormController(
            mockk<Context>(relaxed = true),
            decodeSurvey(),
            LeadFormPresentation.INLINE,
            host
        )
        assertNull(controller)
    }

    @Test
    fun `a form experience never shows its preparation token in text`() {
        val form = decodeSurvey().formExperience!!
        assertFalse(form.toString().contains("REDACTED_PREPARATION_TOKEN"))
        assertFalse(form.toString().contains(form.preparationToken))
    }

    @Test
    fun `a form type is open, so a type added later never breaks an app's code`() {
        assertEquals("lead_generation", FormExperienceType.LEAD_GENERATION.wireName)
        assertEquals("preference_collector", FormExperienceType.PREFERENCE_COLLECTOR.wireName)
        val later = FormExperienceType("quiz_v9")
        assertNotEquals(FormExperienceType.LEAD_GENERATION, later)
        assertNotEquals(FormExperienceType.PREFERENCE_COLLECTOR, later)
        assertEquals(FormExperienceType("quiz_v9"), later)
    }

    // --- the general entry point (createFormController) ----------------------------------------

    private val transport = FakeTransport()
    private val scheduler = FakeScheduler()
    private val context = mockk<Context>(relaxed = true)
    private var lookups = 0

    private val formHost = object : LeadFormHost {
        override fun onRequestClose(controller: LeadFormController) = Unit

        override fun onOpenExternalLink(controller: LeadFormController, purpose: LeadFormLinkPurpose, url: String) =
            Unit
    }

    private val countingProvider = object : LeadFormValueProvider {
        override fun availableKeys(): Set<StandardAttributeKey> = setOf(StandardAttributeKey.EMAIL)

        override fun lookUpValues(keys: Set<StandardAttributeKey>, completion: LeadFormValues) {
            lookups++
            completion.complete(mapOf(StandardAttributeKey.EMAIL to "viewer@example.invalid"))
        }
    }

    /** A descriptor still open for an hour, so the controller treats it as fresh. */
    private fun live(descriptor: JsonObject): Creative {
        val expires = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            .format(java.util.Date(System.currentTimeMillis() + 3_600_000L))
        return decodeSurvey(JsonObject(descriptor + ("expiresAt" to JsonPrimitive(expires))))
    }

    private fun sdk(lead: Boolean = false, surveys: Boolean = false, secure: Boolean = true): Admoai {
        Admoai.initialize(
            SDKConfig(baseUrl = "https://test.admoai.com", apiVersion = "2025-11-01", networkClientEngine = null)
        )
        return Admoai.getInstance().also {
            it.secureFormSurfaceAvailable = { secure }
            it.leadFormScheduler = scheduler
            it.leadFormTransportFactory = { _, _ -> transport }
            if (lead) it.enableInteractiveExperiences(countingProvider)
            if (surveys) it.enablePreferenceCollector()
        }
    }

    private fun opened(c: LeadFormController, keys: List<String>) {
        c.prepare()
        transport.page("bridge-ready")
        transport.page("prepared")
        c.open()
        val activated = if (c.formType == FormExperienceType.PREFERENCE_COLLECTOR) {
            JsonObject(
                LeadFormFixtures.runtimeFixture("activated-preference-collector").let { base ->
                    base + (
                        "payload" to JsonObject(
                            base.getValue("payload").jsonObject +
                                ("requestedAttributeKeys" to buildJsonArray { keys.forEach { add(JsonPrimitive(it)) } })
                        )
                        )
                }
            ).toString()
        } else {
            LeadFormFixtures.activated(keys = keys)
        }
        transport.say(activated)
    }

    @Test
    fun `an app that declared surveys opens a survey through the general entry point`() {
        val c = sdk(
            surveys = true
        ).createFormController(context, live(surveyDescriptor), LeadFormPresentation.INLINE, formHost)
        assertNotNull(c)
        assertEquals(FormExperienceType.PREFERENCE_COLLECTOR, c!!.formType)
        c.prepare()
        assertTrue(
            transport.loads.single().startsWith(contractDescriptor.getValue("launchUrl").jsonPrimitive.content + "#")
        )
    }

    @Test
    fun `an app that did not declare surveys gets no survey controller`() {
        assertNull(
            sdk(
                lead = true
            ).createFormController(context, live(surveyDescriptor), LeadFormPresentation.INLINE, formHost)
        )
    }

    @Test
    fun `a Lead Generation creative opens through the general entry point as a lead form`() {
        val c = sdk(
            lead = true
        ).createFormController(context, live(contractDescriptor), LeadFormPresentation.INLINE, formHost)
        assertNotNull(c)
        assertEquals(FormExperienceType.LEAD_GENERATION, c!!.formType)
        opened(c, listOf("email"))
        assertEquals(1, lookups)
    }

    @Test
    fun `a survey never asks the app for a value, even when its page names keys`() {
        val c = sdk(lead = true, surveys = true)
            .createFormController(context, live(surveyDescriptor), LeadFormPresentation.INLINE, formHost)!!
        opened(c, listOf("email"))
        scheduler.advance(0)
        assertEquals(0, lookups)
        assertTrue(transport.sentOf("prefill").isEmpty())
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
    }

    @Test
    fun `a device without a secure form view gets no survey controller`() {
        assertNull(
            sdk(surveys = true, secure = false)
                .createFormController(context, live(surveyDescriptor), LeadFormPresentation.INLINE, formHost)
        )
    }

    @Test
    fun `turning surveys off disposes every survey controller and keeps lead forms`() {
        val sdk = sdk(lead = true, surveys = true)
        val lead = sdk.createFormController(context, live(contractDescriptor), LeadFormPresentation.INLINE, formHost)!!
        val survey = sdk.createFormController(context, live(surveyDescriptor), LeadFormPresentation.INLINE, formHost)!!
        sdk.disablePreferenceCollector()
        scheduler.advance(0)
        assertEquals(LeadFormState.Disposed, survey.state.value)
        assertNotEquals(LeadFormState.Disposed, lead.state.value)
    }

    @Test
    fun `turning lead forms off disposes every lead controller and keeps surveys`() {
        val sdk = sdk(lead = true, surveys = true)
        val lead = sdk.createFormController(context, live(contractDescriptor), LeadFormPresentation.INLINE, formHost)!!
        val survey = sdk.createFormController(context, live(surveyDescriptor), LeadFormPresentation.INLINE, formHost)!!
        sdk.disableInteractiveExperiences()
        scheduler.advance(0)
        assertEquals(LeadFormState.Disposed, lead.state.value)
        assertNotEquals(LeadFormState.Disposed, survey.state.value)
    }

    @Test
    fun `signing out disposes every form of every type`() {
        val sdk = sdk(lead = true, surveys = true)
        val lead = sdk.createFormController(context, live(contractDescriptor), LeadFormPresentation.INLINE, formHost)!!
        val survey = sdk.createFormController(context, live(surveyDescriptor), LeadFormPresentation.INLINE, formHost)!!
        sdk.disposeAllLeadForms()
        scheduler.advance(0)
        assertEquals(LeadFormState.Disposed, lead.state.value)
        assertEquals(LeadFormState.Disposed, survey.state.value)
    }

    @Test
    fun `a survey requested while surveys are being turned off is never handed out`() {
        val sdk = sdk(lead = true, surveys = true)
        // The opt-out lands after the declaration was read and before the controller registers.
        var interleave = true
        sdk.secureFormSurfaceAvailable = {
            if (interleave) {
                interleave = false
                sdk.disablePreferenceCollector()
            }
            true
        }
        assertNull(sdk.createFormController(context, live(surveyDescriptor), LeadFormPresentation.INLINE, formHost))
        // A lead form created the same way is unaffected by a survey opt-out.
        interleave = false
        assertNotNull(
            sdk.createFormController(context, live(contractDescriptor), LeadFormPresentation.INLINE, formHost)
        )
    }

    @Test
    fun `a completed form's receipt is read the same way whatever its type`() {
        val submitted = LeadFormState.Submitted("lead_01KG000000000000000000L001", "2026-11-12T15:05:00Z")
        assertEquals(submitted.leadId, submitted.responseId)
        assertFalse(submitted.toString().contains("answer"))
    }

    // K3: a survey controller on its own fake page, clock and tracking.

    private var clockNow = 0L
    private val expiry = 1_000_000L
    private val firedUrls = mutableListOf<String>()
    private val noHost = object : LeadFormHost {
        override fun onRequestClose(controller: LeadFormController) = Unit

        override fun onOpenExternalLink(controller: LeadFormController, purpose: LeadFormLinkPurpose, url: String) =
            Unit
    }

    private fun surveyController(
        on: FakeTransport = transport,
        registry: LeadFormRegistry? = null,
        monotonicDeadline: Long? = null,
        elapsed: () -> Long = { 0L }
    ) = LeadFormController(
        descriptor = FormExperience(
            type = FormExperienceType.PREFERENCE_COLLECTOR,
            formId = "form_01KG000000000000000000F101",
            formInstanceId = LeadFormFixtures.instanceId,
            preparedVersionId = "form_version_01KG000000000000000000V101",
            expiresAtEpochMillis = expiry,
            launchUrl = LeadFormFixtures.LAUNCH_URL,
            preparationToken = LeadFormFixtures.TOKEN
        ).also { form -> monotonicDeadline?.let { form.deadlineElapsedRealtimeMillis = it } },
        presentation = LeadFormPresentation.FULL_SCREEN,
        host = noHost,
        transportFactory = { on },
        clock = { clockNow },
        channel = LeadFormFixtures.channel,
        valueProvider = null,
        fireTracking = { firedUrls += it },
        scheduler = scheduler,
        registry = registry,
        elapsedRealtime = elapsed
    )

    private fun stepUrl(n: Int) = LeadFormFixtures.runtimeFixture("step-event")
        .getValue("payload").jsonObject.getValue("url").jsonPrimitive.content.replace("STEP_1", "STEP_$n")

    private fun stepEvent(url: String) = LeadFormFixtures.runtimeFixture("step-event").let { base ->
        JsonObject(
            base + ("payload" to JsonObject(base.getValue("payload").jsonObject + ("url" to JsonPrimitive(url))))
        )
    }.toString()

    private fun reached(stepId: String) = LeadFormFixtures.runtimeFixture("event-form-stage-reach").let { base ->
        JsonObject(
            base + ("payload" to JsonObject(base.getValue("payload").jsonObject + ("stepId" to JsonPrimitive(stepId))))
        )
    }.toString()

    private val firstStep = "form_stage_01KG000000000000000000S001"

    private fun activatedSurvey(c: LeadFormController, on: FakeTransport = transport) {
        c.prepare()
        on.page("bridge-ready")
        on.page("prepared")
        c.open()
        on.page("activated-preference-collector")
    }

    private fun visibleSurvey(c: LeadFormController) {
        activatedSurvey(c)
        c.setVisible(true)
        assertEquals(LeadFormState.Visible, c.state.value)
    }

    @Test
    fun `a survey step is reported once per form instance with the URL its page gave`() {
        val c = surveyController()
        visibleSurvey(c)
        transport.page("step-event")
        transport.page("event-form-stage-reach")
        transport.page("event-form-stage-reach")
        assertEquals(1, firedUrls.size)
        // The URL as the page gave it: the SDK adds no step to it (no decision timing on this descriptor).
        assertEquals(stepUrl(1), firedUrls.single())

        // A reload reactivates the page: the step table is replaced, the fired set is kept.
        transport.page("activated-preference-collector")
        transport.page("step-event")
        transport.page("event-form-stage-reach")
        assertEquals(1, firedUrls.size)
    }

    @Test
    fun `a step the page never gave a URL for is dropped without failing the survey`() {
        val c = surveyController()
        visibleSurvey(c)
        transport.say(reached("form_stage_01KG000000000000000000S009"))
        assertTrue(firedUrls.isEmpty())
        assertEquals(LeadFormState.Visible, c.state.value)
    }

    @Test
    fun `a repeated step URL keeps the first one`() {
        val c = surveyController()
        visibleSurvey(c)
        transport.say(stepEvent(stepUrl(1)))
        transport.say(stepEvent(stepUrl(7)))
        transport.say(reached(firstStep))
        assertEquals(listOf(stepUrl(1)), firedUrls)
    }

    @Test
    fun `a new activation replaces the step URLs of steps not yet reached`() {
        val c = surveyController()
        visibleSurvey(c)
        transport.say(stepEvent(stepUrl(1)))
        // A second activated while the survey is visible changes no state, but replaces the step table.
        transport.page("activated-preference-collector")
        assertEquals(LeadFormState.Visible, c.state.value)
        transport.say(stepEvent(stepUrl(7)))
        transport.say(reached(firstStep))
        assertEquals(listOf(stepUrl(7)), firedUrls)
    }

    @Test
    fun `an expired survey preparation never opens and releases its view`() {
        val c = surveyController()
        c.prepare()
        transport.page("bridge-ready")
        transport.page("prepared")
        clockNow = expiry
        c.open()
        assertEquals(LeadFormState.Expired, c.state.value)
        assertTrue(transport.sentOf("activate").isEmpty())
        assertEquals(1, transport.destroyed)
        // A second tap stays expired: the app is told, never left with a tap that does nothing.
        c.open()
        assertEquals(LeadFormState.Expired, c.state.value)
    }

    @Test
    fun `a survey never tapped expires by itself at its deadline`() {
        val c = surveyController()
        c.prepare()
        transport.page("bridge-ready")
        transport.page("prepared")
        clockNow = expiry - 1
        scheduler.advance(expiry - 1)
        assertEquals(LeadFormState.Prepared, c.state.value)
        clockNow = expiry
        scheduler.advance(1_000)
        assertEquals(LeadFormState.Expired, c.state.value)
        assertEquals(1, transport.destroyed)

        // Tapped before the deadline: the clock alone never ends it.
        clockNow = 0
        val other = FakeTransport()
        val tapped = surveyController(on = other)
        activatedSurvey(tapped, other)
        clockNow = expiry + 1
        scheduler.advance(2 * expiry)
        // Unshown that long, it fails its show deadline as any form does, but it is never expired.
        assertNotEquals(LeadFormState.Expired, tapped.state.value)

        // A Lead Generation form keeps its behaviour: only prepare and open judge its deadline.
        clockNow = 0
        val leadOn = FakeTransport()
        val lead = LeadFormController(
            descriptor = LeadFormFixtures.descriptor(expires = expiry).formExperience,
            presentation = LeadFormPresentation.FULL_SCREEN,
            host = noHost,
            transportFactory = { leadOn },
            clock = { clockNow },
            channel = LeadFormFixtures.channel,
            valueProvider = null,
            scheduler = scheduler
        )
        lead.prepare()
        leadOn.page("bridge-ready")
        leadOn.page("prepared")
        clockNow = expiry + 1
        scheduler.advance(2 * expiry)
        assertNotEquals(LeadFormState.Expired, lead.state.value)
    }

    @Test
    fun `a survey whose deadline passed in the background reads expired as soon as the app is back`() {
        val listeners = mutableListOf<(Boolean) -> Unit>()
        val app = object : LeadFormForeground {
            override var isForeground = true

            override fun observe(listener: (Boolean) -> Unit): () -> Unit {
                listeners += listener
                return { listeners -= listener }
            }
        }
        val c = LeadFormController(
            descriptor = FormExperience(
                type = FormExperienceType.PREFERENCE_COLLECTOR,
                formId = "form_01KG000000000000000000F101",
                formInstanceId = LeadFormFixtures.instanceId,
                preparedVersionId = "form_version_01KG000000000000000000V101",
                expiresAtEpochMillis = expiry,
                launchUrl = LeadFormFixtures.LAUNCH_URL,
                preparationToken = LeadFormFixtures.TOKEN
            ),
            presentation = LeadFormPresentation.FULL_SCREEN,
            host = noHost,
            transportFactory = { transport },
            clock = { clockNow },
            channel = LeadFormFixtures.channel,
            valueProvider = null,
            scheduler = scheduler,
            foreground = app
        )
        c.prepare()
        transport.page("bridge-ready")
        transport.page("prepared")
        app.isForeground = false
        listeners.toList().forEach { it(false) }
        // The device slept: real time passed the deadline, the uptime timer has not fired.
        clockNow = expiry + 60_000
        assertEquals(LeadFormState.Prepared, c.state.value)
        app.isForeground = true
        listeners.toList().forEach { it(true) }
        assertEquals(LeadFormState.Expired, c.state.value)
        assertTrue("the watch stops once the survey ended", listeners.isEmpty())
    }

    @Test
    fun `a survey the app dropped is not kept alive by its deadline watch`() {
        val listeners = mutableListOf<(Boolean) -> Unit>()
        val app = object : LeadFormForeground {
            override var isForeground = true

            override fun observe(listener: (Boolean) -> Unit): () -> Unit {
                listeners += listener
                return { listeners -= listener }
            }
        }
        val dropped = droppedSurvey(app)
        assertEquals("the deadline watch is armed and listening", 1, listeners.size)
        repeat(50) {
            if (dropped.get() == null) return@repeat
            System.gc()
            Thread.sleep(10)
        }
        assertNull("the timer and the foreground listener hold the survey weakly", dropped.get())
        listeners.toList().forEach { it(true) }
        assertTrue("a listener whose survey is gone unsubscribes itself", listeners.isEmpty())
        scheduler.advance(2 * expiry)
    }

    /** A survey created and dropped by the app: no strong reference to it survives this call. */
    private fun droppedSurvey(app: LeadFormForeground) = java.lang.ref.WeakReference(
        LeadFormController(
            descriptor = FormExperience(
                type = FormExperienceType.PREFERENCE_COLLECTOR,
                formId = "form_01KG000000000000000000F101",
                formInstanceId = LeadFormFixtures.instanceId,
                preparedVersionId = "form_version_01KG000000000000000000V101",
                expiresAtEpochMillis = expiry,
                launchUrl = LeadFormFixtures.LAUNCH_URL,
                preparationToken = LeadFormFixtures.TOKEN
            ),
            presentation = LeadFormPresentation.FULL_SCREEN,
            host = noHost,
            transportFactory = { transport },
            clock = { clockNow },
            channel = LeadFormFixtures.channel,
            valueProvider = null,
            scheduler = scheduler,
            foreground = app
        )
    )

    @Test
    fun `a survey page that cannot load for now can be retried in the same view`() {
        val c = surveyController()
        c.open()
        assertEquals(LeadFormState.Preparing, c.state.value)
        transport.loadFailed(null)
        assertEquals(LeadFormState.Failed("temporary_failure", true), c.state.value)
        assertEquals(0, transport.destroyed)
        c.retry()
        assertEquals(2, transport.loads.size)
        transport.page("bridge-ready")
        transport.page("prepared")
        assertEquals(LeadFormState.Activating, c.state.value)
        transport.page("activated-preference-collector")
        assertEquals(LeadFormState.ReadyToShow, c.state.value)
    }

    @Test
    fun `a survey whose completion answer was lost stays on screen for the page to recover`() {
        val c = surveyController()
        visibleSurvey(c)
        val before = c.view()
        transport.page("submitting")
        assertEquals(LeadFormState.Submitting, c.state.value)
        transport.page("submit-failed")
        assertEquals(LeadFormState.Visible, c.state.value)
        assertSame(before, c.view())
        transport.page("submitting")
        transport.page("submitted-preference-collector")
        val done = c.state.value as LeadFormState.Submitted
        assertTrue(done.responseId.startsWith("response_"))
    }

    @Test
    fun `a survey whose renderer was killed can be retried before it opens and ends after`() {
        val c = surveyController()
        c.prepare()
        transport.page("bridge-ready")
        transport.page("prepared")
        c.open()
        transport.gone()
        assertEquals(LeadFormState.Failed("renderer_gone", true), c.state.value)
        c.retry()
        assertEquals(1, transport.renewed)
        transport.page("bridge-ready")
        transport.page("prepared")
        assertEquals(LeadFormState.Activating, c.state.value)

        val other = FakeTransport()
        val shown = surveyController(on = other)
        activatedSurvey(shown, other)
        shown.setVisible(true)
        other.gone()
        assertEquals(LeadFormState.Failed("renderer_gone", false), shown.state.value)
        assertEquals(1, other.destroyed)
    }

    // PC-BR-143, 164, 166: the first open must come within the serve deadline; once opened, the same
    // loaded ad reopens on its session, which only the page and the engine can end.

    private val minute = 60_000L

    private fun prepareFailed(code: String) = LeadFormFixtures.runtimeFixture("prepare-failed").let { base ->
        JsonObject(
            base + (
                "payload" to buildJsonObject {
                    put("errorCode", code)
                    put("retryable", false)
                }
                )
        )
    }.toString()

    @Test
    fun `a survey opened once reopens from the same creative after the serve deadline`() {
        val forms = LeadFormRegistry()
        val first = surveyController(registry = forms)
        forms.register(first, forms.currentGeneration(), forms.currentSurveyGeneration())
        visibleSurvey(first)
        transport.page("step-event")
        transport.page("event-form-stage-reach")
        first.dispose()

        // Minute 20 on the device: the serve deadline (here [expiry]) is long gone.
        clockNow = expiry + 5 * minute
        val again = FakeTransport()
        val reopened = surveyController(on = again, registry = forms)
        forms.register(reopened, forms.currentGeneration(), forms.currentSurveyGeneration())
        reopened.prepare()
        assertEquals(LeadFormState.Preparing, reopened.state.value)
        assertEquals(transport.loads, again.loads)
        again.page("bridge-ready")
        again.page("prepared")
        reopened.open()
        again.page("activated-preference-collector")
        reopened.setVisible(true)
        assertEquals(LeadFormState.Visible, reopened.state.value)
        // The page restores the saved answers; the SDK never reports the step a second time.
        again.page("step-event")
        again.page("event-form-stage-reach")
        assertEquals(1, firedUrls.size)

        // No clock of the SDK's own ends it: only the engine's answer, through the page, does.
        scheduler.advance(120 * minute)
        assertNotEquals(LeadFormState.Expired, reopened.state.value)
    }

    @Test
    fun `a reopened survey ends when the page says its session expired`() {
        val forms = LeadFormRegistry()
        val first = surveyController(registry = forms)
        forms.register(first, forms.currentGeneration(), forms.currentSurveyGeneration())
        activatedSurvey(first)
        first.dispose()

        clockNow = expiry + 60 * minute
        val again = FakeTransport()
        val reopened = surveyController(on = again, registry = forms)
        forms.register(reopened, forms.currentGeneration(), forms.currentSurveyGeneration())
        reopened.open()
        again.page("bridge-ready")
        again.say(prepareFailed("expired"))
        assertEquals(LeadFormState.Expired, reopened.state.value)
    }

    @Test
    fun `a survey never opened expires at the serve deadline as before`() {
        val forms = LeadFormRegistry()
        val prepared = surveyController(registry = forms)
        forms.register(prepared, forms.currentGeneration(), forms.currentSurveyGeneration())
        prepared.prepare()
        transport.page("bridge-ready")
        transport.page("prepared")
        prepared.dispose()

        // Prepared but never opened: a new controller at minute 16 is judged on the serve deadline.
        clockNow = expiry + minute
        val again = FakeTransport()
        val late = surveyController(on = again, registry = forms)
        forms.register(late, forms.currentGeneration(), forms.currentSurveyGeneration())
        late.open()
        assertEquals(LeadFormState.Expired, late.state.value)
        assertTrue(again.loads.isEmpty())
    }

    @Test
    fun `a completed survey reopened shows its completed outcome and is never answered twice`() {
        val forms = LeadFormRegistry()
        val first = surveyController(registry = forms)
        forms.register(first, forms.currentGeneration(), forms.currentSurveyGeneration())
        visibleSurvey(first)
        transport.page("submitting")
        transport.page("submitted-preference-collector")
        assertTrue(first.state.value is LeadFormState.Submitted)
        first.dispose()

        clockNow = expiry + 5 * minute
        val again = FakeTransport()
        val reopened = surveyController(on = again, registry = forms)
        forms.register(reopened, forms.currentGeneration(), forms.currentSurveyGeneration())
        reopened.open()
        again.page("bridge-ready")
        again.page("prepared")
        again.page("activated-preference-collector")
        reopened.setVisible(true)
        // The page shows the completed outcome: the form is on screen, with no new response.
        assertEquals(LeadFormState.Visible, reopened.state.value)
    }

    @Test
    fun `turning surveys off or signing out forgets which surveys were opened`() {
        for (forget in listOf<(LeadFormRegistry) -> Unit>({ it.detachSurveys() }, { it.invalidateAll() })) {
            clockNow = 0
            val forms = LeadFormRegistry()
            val firstOn = FakeTransport()
            val first = surveyController(on = firstOn, registry = forms)
            forms.register(first, forms.currentGeneration(), forms.currentSurveyGeneration())
            activatedSurvey(first, firstOn)
            first.dispose()
            forget(forms)
            clockNow = expiry + 5 * minute
            val again = FakeTransport()
            val late = surveyController(on = again, registry = forms)
            late.open()
            assertEquals(LeadFormState.Expired, late.state.value)
        }
    }

    @Test
    fun `turning Lead Generation off keeps a live survey reopenable`() {
        val forms = LeadFormRegistry()
        val first = surveyController(registry = forms)
        forms.register(first, forms.currentGeneration(), forms.currentSurveyGeneration())
        first.prepare()
        transport.page("bridge-ready")
        transport.page("prepared")
        // Lead Generation turned off while the survey loads: the survey stays, and is opened after it.
        forms.invalidateWhere { it.formType == FormExperienceType.LEAD_GENERATION }
        first.open()
        transport.page("activated-preference-collector")
        first.dispose()

        clockNow = expiry + 5 * minute
        val again = FakeTransport()
        val reopened = surveyController(on = again, registry = forms)
        reopened.open()
        assertEquals(LeadFormState.Preparing, reopened.state.value)
    }

    @Test
    fun `a survey opened after it was detached is not remembered as opened`() {
        val forms = LeadFormRegistry()
        val first = surveyController(registry = forms)
        forms.register(first, forms.currentGeneration(), forms.currentSurveyGeneration())
        first.prepare()
        transport.page("bridge-ready")
        transport.page("prepared")
        // Surveys turned off: the controller is detached; its disposal is still on its way.
        forms.detachSurveys()
        first.open()
        transport.page("activated-preference-collector")

        clockNow = expiry + 5 * minute
        val again = FakeTransport()
        val late = surveyController(on = again, registry = forms)
        late.open()
        assertEquals(LeadFormState.Expired, late.state.value)
    }

    @Test
    fun `a Lead Generation form opened once still expires at its serve deadline`() {
        val forms = LeadFormRegistry()
        fun lead(on: FakeTransport) = LeadFormController(
            descriptor = LeadFormFixtures.descriptor(expires = expiry).formExperience,
            presentation = LeadFormPresentation.FULL_SCREEN,
            host = noHost,
            transportFactory = { on },
            clock = { clockNow },
            channel = LeadFormFixtures.channel,
            valueProvider = null,
            scheduler = scheduler,
            registry = forms
        )
        val firstOn = FakeTransport()
        val first = lead(firstOn)
        assertTrue(forms.register(first, forms.currentGeneration()))
        first.prepare()
        firstOn.page("bridge-ready")
        firstOn.page("prepared")
        first.open()
        firstOn.page("activated")
        first.dispose()

        clockNow = expiry + 5 * minute
        val again = lead(FakeTransport())
        assertTrue(forms.register(again, forms.currentGeneration()))
        again.open()
        assertEquals(LeadFormState.Expired, again.state.value)
    }

    /** Opens a survey on [forms] and disposes it, as a viewer who opened it and closed it. */
    private fun openedAndClosed(forms: LeadFormRegistry, elapsed: () -> Long = { 0L }, monotonic: Long? = null) {
        val on = FakeTransport()
        val first = surveyController(on = on, registry = forms, monotonicDeadline = monotonic, elapsed = elapsed)
        assertTrue(forms.register(first, forms.currentGeneration(), forms.currentSurveyGeneration()))
        activatedSurvey(first, on)
        first.dispose()
    }

    @Test
    fun `a reopened survey nobody taps keeps no deadline timer`() {
        val forms = LeadFormRegistry()
        openedAndClosed(forms)
        for (now in listOf(5 * minute, expiry + 5 * minute)) {
            clockNow = now
            val before = scheduler.pending
            val reopened = surveyController(on = FakeTransport(), registry = forms)
            assertTrue(forms.register(reopened, forms.currentGeneration(), forms.currentSurveyGeneration()))
            assertEquals(before, scheduler.pending)
            reopened.dispose()
        }
    }

    @Test
    fun `a controller created before the first open follows it`() {
        val forms = LeadFormRegistry()
        // The same creative bound in a second slot before the viewer opened it in the first one.
        val second = surveyController(on = FakeTransport(), registry = forms)
        assertTrue(forms.register(second, forms.currentGeneration(), forms.currentSurveyGeneration()))
        openedAndClosed(forms)

        clockNow = expiry + 5 * minute
        scheduler.advance(expiry + 5 * minute)
        assertEquals(LeadFormState.Idle, second.state.value)
        second.open()
        assertEquals(LeadFormState.Preparing, second.state.value)
    }

    @Test
    fun `the first open is judged on the monotonic deadline, a reopen is not`() {
        var elapsedNow = 0L
        val elapsed = { elapsedNow }
        val forms = LeadFormRegistry()
        openedAndClosed(forms, elapsed, monotonic = 15 * minute)

        // The device clock says the deadline is far away; the monotonic one says it passed.
        elapsedNow = 20 * minute
        val reopened =
            surveyController(on = FakeTransport(), registry = forms, monotonicDeadline = 15 * minute, elapsed = elapsed)
        assertTrue(forms.register(reopened, forms.currentGeneration(), forms.currentSurveyGeneration()))
        reopened.open()
        assertEquals(LeadFormState.Preparing, reopened.state.value)

        val fresh = LeadFormRegistry()
        val never =
            surveyController(on = FakeTransport(), registry = fresh, monotonicDeadline = 15 * minute, elapsed = elapsed)
        assertTrue(fresh.register(never, fresh.currentGeneration(), fresh.currentSurveyGeneration()))
        never.open()
        assertEquals(LeadFormState.Expired, never.state.value)
    }

    /** A creative on the shared survey instance whose serve deadline passed [ago] milliseconds ago. */
    private fun servedAgo(ago: Long): Creative {
        val expires = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
            .format(java.util.Date(System.currentTimeMillis() - ago))
        return decodeSurvey(JsonObject(surveyDescriptor + ("expiresAt" to JsonPrimitive(expires))))
    }

    /** Through the SDK: opens the survey, closes it, then taps the same ad after its serve deadline. */
    private fun reopenThroughSdk(sdk: Admoai, between: (Admoai) -> Unit): LeadFormState {
        val first = sdk.createFormController(
            context,
            live(surveyDescriptor),
            LeadFormPresentation.FULL_SCREEN,
            formHost
        )!!
        first.prepare()
        transport.page("bridge-ready")
        transport.page("prepared")
        first.open()
        transport.page("activated-preference-collector")
        first.dispose()
        between(sdk)
        scheduler.advance(0)
        val again = Admoai.getInstance()
            .createFormController(context, servedAgo(5 * minute), LeadFormPresentation.FULL_SCREEN, formHost)
            ?: return LeadFormState.Disposed
        again.open()
        return again.state.value
    }

    @Test
    fun `through the SDK a survey reopens unless surveys were turned off or every form was disposed`() {
        assertEquals(LeadFormState.Preparing, reopenThroughSdk(sdk(lead = true, surveys = true)) {})
        assertEquals(
            LeadFormState.Preparing,
            reopenThroughSdk(sdk(lead = true, surveys = true)) { it.disableInteractiveExperiences() }
        )
        assertEquals(
            LeadFormState.Expired,
            reopenThroughSdk(sdk(lead = true, surveys = true)) {
                it.disablePreferenceCollector()
                it.enablePreferenceCollector()
            }
        )
        assertEquals(
            LeadFormState.Expired,
            reopenThroughSdk(sdk(lead = true, surveys = true)) {
                it.disposeAllLeadForms()
            }
        )
        // A second initialize disposes every form, as at sign-out (publishers re-initialize at logout).
        assertEquals(LeadFormState.Expired, reopenThroughSdk(sdk(lead = true, surveys = true)) { sdk(surveys = true) })
    }
}
