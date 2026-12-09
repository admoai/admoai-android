package com.admoai.sdk.interactive

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * The scenarios of `src/main/kotlin/com/admoai/sdk/interactive/BridgeProtocol.feature`, one test
 * per scenario, named after it, driven by the vendored contract fixtures. `every scenario has a
 * test` holds the binding.
 */
class BridgeProtocolTest {

    private val root = "src/test/resources/interactive-experience-contract/bridge"

    private fun parse(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun read(relative: String): String = File("$root/$relative").readText()

    private fun files(dir: String): List<File> =
        File("$root/$dir").listFiles { f -> f.extension == "json" }!!.sortedBy { it.name }

    private val context = parse(read("context.json"))
    private val instanceId = context.getValue("instanceId").jsonPrimitive.content
    private val channel = context.getValue("channel").jsonPrimitive.content

    private fun session() = BridgeSession(instanceId, channel)

    private fun encodeFixture(session: BridgeSession, file: File): String {
        val envelope = parse(file.readText())
        return session.encode(
            envelope.getValue("type").jsonPrimitive.content,
            envelope.getValue("payload").jsonObject
        )
    }

    /**
     * One instance's whole conversation over every valid fixture, each message after the messages
     * it depends on: `true` = the app sends it, `false` = it arrives from the page.
     */
    private val conversation = listOf(
        false to "bridge-ready", true to "initialize", true to "initialize-inline", false to "prepared",
        false to "prepare-failed", true to "retry-prepare", true to "activate", false to "activated",
        true to "prefill", false to "prefill-applied", true to "became-visible", true to "became-hidden",
        true to "back", false to "fatal-error", false to "request-close", false to "request-external-url",
        false to "event", false to "submitting", false to "submit-failed", false to "submitting",
        false to "submitted", true to "dispose"
    )

    /** A survey's conversation: no prefill, its own activation, step URLs and receipt. */
    private val surveyConversation = listOf(
        false to "bridge-ready", true to "initialize", false to "prepared", true to "activate",
        false to "activated-preference-collector", false to "step-event", true to "became-visible",
        false to "event", false to "event-form-stage-reach", false to "submitting",
        false to "submitted-preference-collector", false to "request-external-url", true to "dispose"
    )

    /** The runtime fixtures only a survey exchanges. */
    private val surveyOnlyFixtures =
        setOf(
            "activated-preference-collector",
            "step-event",
            "event-form-stage-reach",
            "submitted-preference-collector"
        )

    private fun surveySession() = BridgeSession(instanceId, channel, FormExperienceType.PREFERENCE_COLLECTOR)

    private fun surveySessionThrough(last: String): BridgeSession = surveySession().also { s ->
        for ((appSends, name) in surveyConversation) {
            if (appSends) {
                encodeFixture(s, File("$root/app-to-runtime/$name.json"))
            } else {
                accepted(s.receive(read("runtime-to-app/$name.json")))
            }
            if (name == last) return@also
        }
    }

    /** The valid runtime fixtures in an order that respects each message's `after`. */
    private val runtimeOrder = conversation.filter { !it.first }.map { it.second }

    /** A session that has exchanged the conversation up to and including [last]. */
    private fun sessionThrough(last: String): BridgeSession = session().also { s ->
        for ((appSends, name) in conversation) {
            if (appSends) {
                encodeFixture(s, File("$root/app-to-runtime/$name.json"))
            } else {
                accepted(s.receive(read("runtime-to-app/$name.json")))
            }
            if (name == last) break
        }
    }

    private fun sessionAfterEverything(): BridgeSession = sessionThrough(conversation.last().second)

    private fun accepted(r: Received): Received.Accepted {
        if (r !is Received.Accepted) fail("expected accepted, got ${(r as Received.Refused).reason}")
        return r as Received.Accepted
    }

    private fun refused(r: Received): String {
        if (r !is Received.Refused) fail("expected refused")
        return (r as Received.Refused).reason
    }

    @Test
    fun `every scenario has a test`() {
        val feature = File("src/main/kotlin/com/admoai/sdk/interactive/BridgeProtocol.feature")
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
    fun `every valid runtime message of the contract is accepted in its order`() {
        val contract =
            parse(File("src/main/resources/com/admoai/sdk/interactive/contract/bridge-messages.json").readText())
        val runtimeTypes = contract.getValue("messages").jsonArray
            .map { it.jsonObject }
            .filter { it.getValue("direction").jsonPrimitive.content == "runtime_to_app" }
            .map { it.getValue("type").jsonPrimitive.content }
            .toSet()
        val fixtureNames = files("runtime-to-app").map { it.nameWithoutExtension }.toSet()
        assertEquals(
            "the lead order lists every runtime fixture but the survey-only ones",
            fixtureNames - surveyOnlyFixtures,
            runtimeOrder.toSet()
        )
        assertEquals(
            "every runtime message has a fixture",
            runtimeTypes,
            fixtureNames.map { parse(read("runtime-to-app/$it.json")).getValue("type").jsonPrimitive.content }.toSet()
        )

        assertEquals(
            "the conversation sends every app fixture",
            files("app-to-runtime").map { it.nameWithoutExtension }.toSet(),
            conversation.filter { it.first }.map { it.second }.toSet()
        )

        val s = session()
        conversation.forEach { (appSends, name) ->
            if (appSends) {
                encodeFixture(s, File("$root/app-to-runtime/$name.json"))
                return@forEach
            }
            val text = read("runtime-to-app/$name.json")
            val got = accepted(s.receive(text))
            assertEquals(parse(text).getValue("type").jsonPrimitive.content, got.type)
            assertEquals(parse(text).getValue("payload"), got.payload)
        }
    }

    @Test
    fun `every invalid runtime message of the contract is refused`() {
        val invalid = files("invalid/runtime-to-app")
        assertTrue(invalid.isNotEmpty())
        invalid.forEach { file ->
            val reason = refused(sessionAfterEverything().receive(file.readText()))
            assertNotEquals("${file.name} must be refused on its own fault", "out_of_order", reason)
        }
    }

    @Test
    fun `a message for another instance or channel is refused`() {
        val prepared = parse(read("runtime-to-app/prepared.json"))
        val s = sessionThrough("initialize")
        assertEquals("wrong_instance", refused(s.receive(read("invalid/app-to-runtime/wrong-instance.json"))))
        val otherInstance = JsonObject(
            prepared +
                ("instanceId" to kotlinx.serialization.json.JsonPrimitive("form_instance_01KG000000000000000000N999"))
        )
        assertEquals("wrong_instance", refused(s.receive(otherInstance.toString())))
        assertEquals("wrong_channel", refused(s.receive(read("invalid/runtime-to-app/wrong-channel.json"))))
        // The right identity is still accepted afterwards.
        accepted(s.receive(prepared.toString()))
    }

    @Test
    fun `a message that arrives before the message it depends on is refused`() {
        val s = sessionThrough("bridge-ready")
        assertEquals("out_of_order", refused(s.receive(read("runtime-to-app/prepared.json"))))
        s.encode("initialize", parse(read("app-to-runtime/initialize.json")).getValue("payload").jsonObject)
        accepted(s.receive(read("runtime-to-app/prepared.json")))
        // The SDK holds itself to the same rule: back is never sent before the form became visible.
        val early = sessionThrough("prefill-applied")
        val back = parse(read("invalid/app-to-runtime/back-before-visible.json"))
        try {
            early.encode("back", back.getValue("payload").jsonObject)
            fail("back before became_visible must not be encodable")
        } catch (e: IllegalArgumentException) {
            assertEquals("out_of_order", e.message)
        }
        early.encode("became_visible", buildJsonObject {})
        early.encode("back", back.getValue("payload").jsonObject)
    }

    @Test
    fun `each submission outcome answers one submission the form announced`() {
        val s = sessionThrough("event")
        assertEquals("out_of_order", refused(s.receive(read("runtime-to-app/submitted.json"))))
        accepted(s.receive(read("runtime-to-app/submitting.json")))
        accepted(s.receive(read("runtime-to-app/submit-failed.json")))
        assertEquals("out_of_order", refused(s.receive(read("runtime-to-app/submit-failed.json"))))
        assertEquals("out_of_order", refused(s.receive(read("runtime-to-app/submitted.json"))))
        accepted(s.receive(read("runtime-to-app/submitting.json")))
        accepted(s.receive(read("runtime-to-app/submitted.json")))
        assertEquals("out_of_order", refused(s.receive(read("runtime-to-app/submitted.json"))))
    }

    @Test
    fun `a message that repeats a key is refused`() {
        val event = read("runtime-to-app/event.json").trim()
        val activated = read("runtime-to-app/activated.json").trim()
        val repeats = listOf(
            // envelope: a second "type"
            event.replaceFirst("{", "{\"type\":\"event\","),
            // the same, with the key written as escapes
            event.replaceFirst("{", "{\"\\u0074ype\":\"event\","),
            // payload: a second key inside the payload object
            event.replaceFirst("\"payload\": {", "\"payload\": {\"name\":\"form_open\","),
            // an object nested in a list
            activated.replaceFirst("\"name\": ", "\"name\": \"form_open\", \"name\": ")
        )
        repeats.forEach { text ->
            assertNotEquals("the case really repeats a key", text, event)
            assertNotEquals("the case really repeats a key", text, activated)
            val reason = refused(sessionAfterEverything().receive(text))
            assertEquals("repeated_key", reason)
            assertFalse(reason.contains("name") || reason.contains("type\""))
        }
        // Sibling objects in a list may share keys: the contract's activated fixture has several events.
        accepted(sessionThrough("activate").receive(activated))
    }

    @Test
    fun `a failure the contract marks final is never retryable`() {
        // Every code prepare_failed can carry is in the contract's error catalog.
        val contract =
            parse(File("src/main/resources/com/admoai/sdk/interactive/contract/bridge-messages.json").readText())
        val prepareFailed = contract.getValue("messages").jsonArray.map { it.jsonObject }
            .single { it.getValue("type").jsonPrimitive.content == "prepare_failed" }
        val codes = prepareFailed.getValue("payload").jsonObject.getValue("errorCode").jsonObject
            .getValue("enum").jsonArray.map { it.jsonPrimitive.content }
        val catalog =
            parse(File("src/main/resources/com/admoai/sdk/interactive/contract/error-codes.json").readText())
                .getValue("codes").jsonArray.associate {
                    it.jsonObject.getValue("key").jsonPrimitive.content to
                        (it.jsonObject.getValue("retryable").jsonPrimitive.content == "true")
                }
        assertTrue("every prepare_failed code is catalogued", catalog.keys.containsAll(codes))
        codes.forEach { code ->
            assertEquals(code, catalog.getValue(code), BridgeProtocol.retryable(code, true))
            assertFalse(code, BridgeProtocol.retryable(code, false))
        }
        assertFalse(BridgeProtocol.retryable("expired", true))
        assertTrue(BridgeProtocol.retryable("temporary_failure", true))
    }

    @Test
    fun `a message over the size limit is refused before it is parsed`() {
        val s = sessionAfterEverything()
        assertEquals("too_large", refused(s.receive(read("invalid/runtime-to-app/oversized-message.json"))))
        // Not JSON at all, yet reported as too large: it was never parsed.
        assertEquals("too_large", refused(s.receive("x".repeat(BridgeProtocol.maxMessageBytes + 1))))
        // Multi-byte text counts bytes, not characters.
        assertEquals("too_large", refused(s.receive("é".repeat(BridgeProtocol.maxMessageBytes / 2 + 1))))
    }

    @Test
    fun `a page that speaks an unknown bridge version is refused`() {
        val s = session()
        assertEquals(
            "bad_payload:bridgeVersion",
            refused(s.receive(read("invalid/runtime-to-app/unknown-bridge-version.json")))
        )
        // Nothing was recorded: a bridge version this SDK knows is accepted next.
        accepted(s.receive(read("runtime-to-app/bridge-ready.json")))
    }

    @Test
    fun `messages the SDK sends match the contract byte for byte in meaning`() {
        files("app-to-runtime").forEach { file ->
            val envelope = parse(file.readText())
            val text = sessionAfterEverything().encode(
                envelope.getValue("type").jsonPrimitive.content,
                envelope.getValue("payload").jsonObject
            )
            assertEquals(file.name, envelope, parse(text))
            assertEquals(
                "field order",
                listOf("type", "instanceId", "channel", "payload"),
                parse(text).keys.toList()
            )
        }
        // A repeated key cannot be produced at all: the SDK encodes a JsonObject, which holds each key
        // once, so the contract's repeated-key prefill comes out with every key once.
        val repeated = File("$root/invalid/app-to-runtime/prefill-repeated-key.json").readText()
        val reencoded = sessionThrough(
            "prefill-applied"
        ).encode("prefill", parse(repeated).getValue("payload").jsonObject)
        assertEquals(1, Regex("\"email\"").findAll(reencoded).count())
        assertEquals(2, Regex("\"email\"").findAll(repeated).count())

        // And the contract's invalid app messages are never produced, in the state the contract
        // describes for its order-dependent fixture: everything up to prefill_applied exchanged.
        // The page tolerates some prefill entries (an unknown key, a value over its bound) by
        // dropping them, but the SDK never sends them either.
        val neverSent = files("invalid/app-to-runtime").filter {
            it.name != "wrong-instance.json" && it.name != "prefill-repeated-key.json"
        } + files("tolerated/app-to-runtime").filter { !it.name.endsWith(".outcome.json") }
        assertTrue(neverSent.any { it.parentFile.name == "app-to-runtime" && it.path.contains("tolerated") })
        // Each is refused on its own fault: a payload one, except where the fixture's point is the
        // type or the order.
        val expectedReason = mapOf(
            "back-before-visible.json" to "out_of_order",
            "back-with-payload.json" to "bad_payload:unknown_field",
            "initialize-missing-presentation.json" to "bad_payload:presentation",
            "initialize-unknown-presentation.json" to "bad_payload:presentation",
            "prefill-non-string-value.json" to "bad_payload:values",
            "prefill-proto-non-string-value.json" to "bad_payload:values",
            "runtime-message-from-app.json" to "unknown_type",
            "unknown-type.json" to "unknown_type",
            "integer-like-key.json" to "bad_payload:values",
            "mixed-entries.json" to "bad_payload:values",
            "oversized-value.json" to "bad_payload:values",
            "proto-key.json" to "bad_payload:values",
            "unknown-prefill-key.json" to "bad_payload:values"
        )
        neverSent.forEach { file ->
            val envelope = parse(file.readText())
            val session = sessionThrough("prefill-applied")
            val e = try {
                session.encode(
                    envelope.getValue("type").jsonPrimitive.content,
                    envelope.getValue("payload").jsonObject
                )
                null
            } catch (e: IllegalArgumentException) {
                e
            }
            assertTrue("${file.name} must not be encodable", e != null)
            assertEquals(file.name, expectedReason.getValue(file.name), e!!.message)
            assertFalse(e.message!!.contains("AAAA"))
        }
    }

    @Test
    fun `text with quotes, newlines and Unicode crosses the bridge as data`() {
        val value = "He said \"hi\"\nline two 😀 </script><script>alert(1)</script> \\  "
        val text = sessionThrough("activated").encode(
            "prefill",
            JsonObject(
                mapOf("values" to JsonObject(mapOf("fullName" to kotlinx.serialization.json.JsonPrimitive(value))))
            )
        )
        val decoded = parse(text)
        assertEquals(
            value,
            decoded.getValue(
                "payload"
            ).jsonObject.getValue("values").jsonObject.getValue("fullName").jsonPrimitive.content
        )
        assertEquals(setOf("type", "instanceId", "channel", "payload"), decoded.keys)
        assertFalse("one line: the newline is escaped", text.contains('\n'))
        assertTrue(text.contains("\\\"hi\\\""))
    }

    @Test
    fun `a refused message is never echoed`() {
        val secret = "alex.secret@example.invalid"
        val s = sessionAfterEverything()
        val extraField =
            """{"type":"submitted","instanceId":"$instanceId","channel":"$channel","payload":""" +
                """{"leadId":"lead_01KG000000000000000000W001","submittedAt":"2026-11-12T15:04:05Z","$secret":"x"}}"""
        val extraValue =
            """{"type":"submitted","instanceId":"$instanceId","channel":"$channel","payload":""" +
                """{"leadId":"$secret","submittedAt":"2026-11-12T15:04:05Z"}}"""
        val malformed = """{"type":"submitted","payload":"$secret""""
        listOf(extraField, extraValue, malformed).forEach { text ->
            val reason = refused(s.receive(text))
            assertFalse(reason.contains("alex"))
            assertFalse(reason.contains("secret"))
            assertTrue("a fixed reason: $reason", Regex("^[a-z_]+(:[A-Za-z_]+)?$").matches(reason))
        }
        assertEquals("bad_payload:unknown_field", refused(s.receive(extraField)))
        assertEquals("bad_payload:leadId", refused(s.receive(extraValue)))
        assertEquals("not_json", refused(s.receive(malformed)))
    }

    @Test
    fun `a minted channel matches the contract and differs each time`() {
        val a = newChannel()
        val b = newChannel()
        assertEquals(32, a.length)
        assertTrue(BridgeProtocol.validChannel(a))
        assertNotEquals(a, b)
    }

    @Test
    fun `the prefill gender must be one of the catalog's options`() {
        fun prefill(gender: String) = JsonObject(
            mapOf(
                "values" to JsonObject(mapOf("gender" to kotlinx.serialization.json.JsonPrimitive(gender)))
            )
        )
        sessionThrough("activated").encode("prefill", prefill("female"))
        try {
            sessionThrough("activated").encode("prefill", prefill("unicorn"))
            fail("an unknown gender must not be encoded")
        } catch (e: IllegalArgumentException) {
            assertFalse(e.message!!.contains("unicorn"))
        }
    }

    @Test
    fun `an identifier with anything after it is refused`() {
        val prepared = parse(read("runtime-to-app/prepared.json"))
        val id = prepared.getValue("payload").jsonObject.getValue("preparedVersionId").jsonPrimitive.content
        val s = sessionThrough("initialize")
        val withNewline = prepared.toString().replace(id, "$id\\n")
        assertTrue("the case really ends the identifier in an escaped newline", withNewline.contains("$id\\n"))
        assertEquals("bad_payload:preparedVersionId", refused(s.receive(withNewline)))
        accepted(s.receive(prepared.toString()))
    }

    @Test
    fun `a message with a raw control character inside a string is refused`() {
        val ready = read("runtime-to-app/bridge-ready.json")
        val version = parse(ready).getValue("payload").jsonObject.getValue("runtimeVersion").jsonPrimitive.content
        val raw = ready.replace(version, version + "\n")
        val escaped = ready.replace(version, version + "\\n")
        assertNotEquals(ready, raw)
        assertNotEquals(ready, escaped)
        val s = session()
        assertEquals("not_json", refused(s.receive(raw)))
        assertEquals("not_json", refused(s.receive(ready.replace(version, version + "\u0001"))))
        accepted(s.receive(escaped))
    }

    @Test
    fun `a message nested far deeper than any the contract defines is refused`() {
        val s = session()
        // Within the byte limit, deep enough to overflow a recursive parser's stack.
        val levels = BridgeProtocol.maxMessageBytes / 2 - 64
        val deep = "{\"type\":\"bridge_ready\",\"payload\":" + "[".repeat(levels) + "]".repeat(levels) + "}"
        assertTrue(deep.length <= BridgeProtocol.maxMessageBytes)
        assertEquals("too_deep", refused(s.receive(deep)))
        // Brackets inside a string are data, not nesting.
        val ready = read("runtime-to-app/bridge-ready.json")
        val version = parse(ready).getValue("payload").jsonObject.getValue("runtimeVersion").jsonPrimitive.content
        val bracketed = session().receive(ready.replace(version, "[".repeat(40)))
        assertFalse(bracketed is Received.Refused && bracketed.reason == "too_deep")
        accepted(session().receive(ready))
    }

    @Test
    fun `a bridge needs an instance and channel the contract allows`() {
        val badChannel = assertThrows(IllegalArgumentException::class.java) { BridgeSession(instanceId, "short") }
        assertEquals("bad_channel", badChannel.message)
        val badInstance = assertThrows(IllegalArgumentException::class.java) { BridgeSession("short", channel) }
        assertEquals("bad_instance_id", badInstance.message)
        assertFalse(badChannel.message!!.contains("short"))
        BridgeSession(instanceId, newChannel()).encode("dispose", buildJsonObject {})
    }

    @Test
    fun `a message that would exceed the size limit once serialized is never sent`() {
        val initialize = parse(read("app-to-runtime/initialize.json")).getValue("payload").jsonObject
        val token = kotlinx.serialization.json.JsonPrimitive("\u0000".repeat(4096))
        val oversized = JsonObject(initialize + ("preparationToken" to token))
        val s = sessionThrough("bridge-ready")
        val e = assertThrows(IllegalArgumentException::class.java) { s.encode("initialize", oversized) }
        assertEquals("too_large", e.message)
        assertFalse("a refused message is not recorded", s.hasExchanged("initialize"))
        s.encode("initialize", initialize)
        assertTrue(s.hasExchanged("initialize"))
    }

    @Test
    fun `the handshake deadlines are the contract's`() {
        val fixture = Json.parseToJsonElement(read("handshake-deadlines.json")).jsonObject
        val bridge = Json.parseToJsonElement(
            File("src/main/resources/com/admoai/sdk/interactive/contract/bridge-messages.json").readText()
        ).jsonObject
        val sdk = mapOf(
            "bridgeReadyTimeoutMs" to BridgeContract.bridgeReadyTimeoutMs,
            "preparedTimeoutMs" to BridgeContract.preparedTimeoutMs,
            "activatedTimeoutMs" to BridgeContract.activatedTimeoutMs,
            "prefillAppliedTimeoutMs" to BridgeContract.prefillAppliedTimeoutMs
        )
        val keys = fixture.getValue("deadlines").jsonArray.map { it.jsonObject.getValue("key").jsonPrimitive.content }
        assertEquals(sdk.keys, keys.toSet())
        keys.forEach { key ->
            assertEquals(key, bridge.getValue(key).jsonPrimitive.content.toLong(), sdk.getValue(key))
            assertTrue(key, sdk.getValue(key) > 0)
        }
        val outcome = fixture.getValue("outcome").jsonObject
        assertEquals(outcome.getValue("errorCode").jsonPrimitive.content, BridgeContract.handshakeTimeoutErrorCode)
        assertEquals("true", outcome.getValue("retryable").jsonPrimitive.content)
        assertTrue(BridgeProtocol.retryable(BridgeContract.handshakeTimeoutErrorCode, true))
    }

    @Test
    fun `every valid survey message of the contract is accepted in a survey's order`() {
        val s = surveySession()
        surveyConversation.forEach { (appSends, name) ->
            if (appSends) {
                encodeFixture(s, File("$root/app-to-runtime/$name.json"))
                return@forEach
            }
            val text = read("runtime-to-app/$name.json")
            val got = accepted(s.receive(text))
            assertEquals(parse(text).getValue("payload"), got.payload)
        }
    }

    @Test
    fun `a lead form keeps its strict order and refuses what only a survey sends`() {
        val s = sessionThrough("activated")
        // became_visible still waits for prefill_applied on a lead form.
        val early = runCatching { encodeFixture(s, File("$root/app-to-runtime/became-visible.json")) }
        assertEquals("out_of_order", early.exceptionOrNull()?.message)
        assertEquals("not_for_form_type", refused(s.receive(read("runtime-to-app/step-event.json"))))
        assertEquals(
            "not_for_form_type",
            refused(sessionThrough("event").receive(read("runtime-to-app/event-form-stage-reach.json")))
        )
        assertEquals(
            "wrong_form_type",
            refused(sessionThrough("activate").receive(read("runtime-to-app/activated-preference-collector.json")))
        )
        // A lead page never sends formType: the one value it can take names a survey.
        val namedLead = parse(read("runtime-to-app/activated.json")).let { base ->
            JsonObject(
                base + (
                    "payload" to JsonObject(
                        base.getValue("payload").jsonObject + ("formType" to JsonPrimitive("lead_generation"))
                    )
                    )
            )
        }.toString()
        assertEquals("bad_payload:formType", refused(sessionThrough("activate").receive(namedLead)))
        // A lead receipt carrying a survey's id is refused.
        val bothIds = sessionThrough("submit-failed").also {
            accepted(it.receive(read("runtime-to-app/submitting.json")))
        }
        assertTrue(refused(bothIds.receive(read("invalid/runtime-to-app/submitted-both-ids.json"))).isNotEmpty())
        val submitting = sessionThrough("submit-failed").also {
            accepted(it.receive(read("runtime-to-app/submitting.json")))
        }
        assertEquals(
            "wrong_receipt",
            refused(submitting.receive(read("runtime-to-app/submitted-preference-collector.json")))
        )
    }

    @Test
    fun `a survey exchanges no prefill and refuses a lead's activation and receipt`() {
        assertEquals(
            "wrong_form_type",
            refused(surveySessionThrough("activate").receive(read("runtime-to-app/activated.json")))
        )
        val s = surveySessionThrough("activated-preference-collector")
        val prefill = runCatching { encodeFixture(s, File("$root/app-to-runtime/prefill.json")) }
        assertEquals("not_for_form_type", prefill.exceptionOrNull()?.message)
        // Never answered, since a survey sends no prefill: refused whatever came before.
        refused(s.receive(read("runtime-to-app/prefill-applied.json")))
        val submitting = surveySessionThrough("submitting")
        assertEquals("wrong_receipt", refused(submitting.receive(read("runtime-to-app/submitted.json"))))
    }
}
