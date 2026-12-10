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
}
