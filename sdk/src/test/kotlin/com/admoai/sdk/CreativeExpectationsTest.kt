package com.admoai.sdk

import com.admoai.sdk.e2e.SUPPORTED_SCHEMA_VERSIONS
import com.admoai.sdk.model.response.Creative
import com.admoai.sdk.model.response.SlideChange
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * Feature: The live scenario runner explains itself and refuses malformed manifests
 *   As the SDK team reading a red cross-SDK run
 *   I want failures to name the beacon or step that is wrong
 *   So that a typo in a manifest never passes, crashes with an NPE, or reads as an opaque URL
 */
class CreativeExpectationsTest {

    private val json = Json { ignoreUnknownKeys = true }

    private fun obj(text: String): JsonObject = json.parseToJsonElement(text).jsonObject

    private val creative: Creative = json.decodeFromString(
        """
        {
          "contents": [],
          "advertiser": {"name": "Acme"},
          "tracking": {
            "clicks": [{"key": "default", "url": "https://t/click"}],
            "custom": [{"key": "expand", "url": "https://t/custom/expand"}]
          }
        }
        """
    )

    private fun refusal(step: String): String = try {
        parseSlideStep("F99", obj(step))
        fail("expected the step to be refused: $step")
        ""
    } catch (e: AssertionError) {
        e.message.orEmpty()
    }

    @Test
    fun `a custom beacon resolves, is described and is expected under the same name`() {
        val beacon = obj("""{"custom": "expand"}""")
        val url = resolveBeacon(beacon, creative)
        assertEquals("https://t/custom/expand", url)
        assertEquals("{custom expand}", describeBeacon(url!!, creative))
        assertEquals("{custom expand}", describeExpected(beacon))
    }

    @Test
    fun `a dispatched custom beacon that was expected matches, and a missing one names the key`() {
        checkDispatchedBeacons(
            "F99",
            json.parseToJsonElement("""[{"custom": "expand"}]"""),
            creative,
            listOf("https://t/custom/expand")
        )
        val message = try {
            checkDispatchedBeacons("F99", json.parseToJsonElement("""[{"custom": "expand"}]"""), creative, emptyList())
            ""
        } catch (e: AssertionError) {
            e.message.orEmpty()
        }
        assertTrue(message, message.contains("{custom expand}"))
    }

    @Test
    fun `an unknown url is not described`() {
        assertNull(describeBeacon("https://t/unknown", creative))
    }

    @Test
    fun `well-formed steps parse`() {
        assertEquals(SlideStep.SlideView(2), parseSlideStep("F99", obj("""{"slideView": 2}""")))
        assertEquals(SlideStep.SlideClick(1), parseSlideStep("F99", obj("""{"slideClick": 1}""")))
        assertEquals(SlideStep.FireClick(null), parseSlideStep("F99", obj("""{"fireClick": null}""")))
        assertEquals(SlideStep.FireClick("save"), parseSlideStep("F99", obj("""{"fireClick": "save"}""")))
    }

    @Test
    fun `a slide position that is not a positive whole number is refused with the step shown`() {
        listOf("0", "-1", "\"1\"", "1.5", "null", "true", "{}").forEach { bad ->
            val step = """{"slideView": $bad}"""
            assertTrue("$step -> ${refusal(step)}", refusal(step).contains("slideView must be a positive whole number"))
        }
        assertTrue(refusal("""{"slideClick": "x"}""").contains("""{"slideClick":"x"}"""))
    }

    @Test
    fun `fireClick that is neither null nor a string is refused`() {
        listOf("1", "true", "{}", "[]").forEach { bad ->
            val message = refusal("""{"fireClick": $bad}""")
            assertTrue(message, message.contains("fireClick must be null or a click key string"))
        }
    }

    @Test
    fun `an empty or multi-action step is refused`() {
        assertTrue(refusal("{}").contains("exactly one action"))
        assertTrue(refusal("""{"slideView": 1, "slideClick": 1}""").contains("exactly one action"))
    }

    // ---- schemaVersion 12: the slideChange step ----

    @Test
    fun `slideChange steps parse`() {
        assertEquals(
            SlideStep.Change(2, SlideChange.USER),
            parseSlideStep("F99", obj("""{"slideChange": {"slide": 2, "change": "user"}}"""))
        )
        assertEquals(
            SlideStep.Change(1, SlideChange.AUTOMATIC),
            parseSlideStep("F99", obj("""{"slideChange": {"slide": 1, "change": "automatic"}}"""))
        )
    }

    @Test
    fun `a malformed slideChange step is refused with the step shown`() {
        listOf(
            """{"slide": 2, "change": "swipe"}""",
            """{"slide": 2}""",
            """{"change": "user"}""",
            """{"slide": "2", "change": "user"}""",
            """{"slide": 0, "change": "user"}""",
            """{"slide": 1.5, "change": "user"}""",
            """{"slide": 2, "change": "user", "extra": 1}""",
            """{"slide": 2, "change": 1}""",
            "\"user\"",
            "null"
        ).forEach { bad ->
            val step = """{"slideChange": $bad}"""
            val message = refusal(step)
            assertTrue("$step -> $message", message.contains("slideChange") && message.contains("slideTracking step"))
        }
        assertTrue(
            refusal(
                """{"slideChange": {"slide": 1, "change": "user"}, "slideView": 1}"""
            ).contains("exactly one action")
        )
    }

    @Test
    fun `a slideChange step owns its view then the swipe of its kind`() {
        val user = SlideStep.Change(2, SlideChange.USER)
        val auto = SlideStep.Change(2, SlideChange.AUTOMATIC)
        val view = "{slide 2, view slide_view}"
        val swipe = "{slide 2, view slide_swipe}"
        val autoSwipe = "{slide 2, view slide_auto_swipe}"
        // Pass paths.
        checkSlideChangeStepBeacons("F99", user, listOf(view, swipe))
        checkSlideChangeStepBeacons("F99", user, listOf(swipe))
        checkSlideChangeStepBeacons("F99", auto, listOf(view, autoSwipe))
        checkSlideChangeStepBeacons("F99", auto, emptyList())
        // Fail paths.
        listOf(
            user to listOf(view, autoSwipe),
            auto to listOf(view, swipe),
            user to listOf(view, swipe, swipe),
            user to listOf(swipe, view),
            user to listOf("{slide 1, view slide_view}", swipe),
            user to listOf(view, "{slide 2, click default}")
        ).forEach { (step, got) ->
            try {
                checkSlideChangeStepBeacons("F99", step, got)
                fail("$step with $got should fail")
            } catch (e: AssertionError) {
                assertTrue(e.message.orEmpty(), e.message.orEmpty().contains("slideChange"))
            }
        }
    }

    @Test
    fun `a swipe beacon is described by its key and the schema versions include 12`() {
        val swiped: Creative = json.decodeFromString(
            """
            {"contents": [{"key": "slides", "type": "slides", "value": [{"slideId": "slide_1", "position": 1,
              "contents": [], "tracking": {"views": [{"key": "slide_swipe", "url": "https://t/sw"}]}}]}],
             "advertiser": {"name": "Acme"}, "tracking": {}}
            """
        )
        assertEquals("{slide 1, view slide_swipe}", describeBeacon("https://t/sw", swiped))
        assertEquals("slide_swipe", swipeKey(SlideChange.USER))
        assertEquals("slide_auto_swipe", swipeKey(SlideChange.AUTOMATIC))
        assertTrue(12 in SUPPORTED_SCHEMA_VERSIONS)
        assertTrue((6..11).all { it in SUPPORTED_SCHEMA_VERSIONS })
    }
}
