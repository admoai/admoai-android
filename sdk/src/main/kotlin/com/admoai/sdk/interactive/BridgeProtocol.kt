package com.admoai.sdk.interactive

import com.admoai.sdk.serialization.parseRfc3339ToEpochMillis
import java.security.SecureRandom
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * The bridge rules of the shared contract pack, read as data from the two JSON resources under
 * `com/admoai/sdk/interactive/contract/`: no limit, pattern or message shape is written in code.
 * Pure Kotlin, so it runs in JVM tests.
 */
internal object BridgeProtocol {
    private const val RESOURCE_DIR = "/com/admoai/sdk/interactive/contract/"

    internal class MessageSpec(
        val type: String,
        val direction: String,
        val after: List<String>,
        val fields: Map<String, JsonObject>,
        /** Exactly one of these fields must be present (the message-level `exactlyOneOf`). */
        val exactlyOneOf: List<String> = emptyList()
    )

    private fun load(name: String): JsonObject {
        val stream = BridgeProtocol::class.java.getResourceAsStream(RESOURCE_DIR + name)
            ?: throw IllegalStateException("missing contract resource $name")
        val text = stream.use { it.readBytes().toString(Charsets.UTF_8) }
        return Json.parseToJsonElement(text).jsonObject
    }

    internal val bridge: JsonObject by lazy { load("bridge-messages.json") }
    internal val standardFields: JsonObject by lazy { load("standard-fields.json") }

    val maxMessageBytes: Int by lazy { bridge.getValue("maxMessageBytes").jsonPrimitive.int() }

    private val retryableByCode: Map<String, Boolean> by lazy {
        load("error-codes.json").getValue("codes").jsonArray.associate {
            val code = it.jsonObject
            code.getValue("key").jsonPrimitive.content to (code.getValue("retryable").jsonPrimitive.content == "true")
        }
    }

    /**
     * Whether a failure the page reports may be retried: only when the page says so AND the contract's
     * error-codes.json does not mark the code final. A code the catalog does not list keeps the page's
     * answer.
     */
    fun retryable(errorCode: String, pageSaysRetryable: Boolean): Boolean =
        pageSaysRetryable && retryableByCode[errorCode] != false

    private val envelopeSpec: JsonObject by lazy { bridge.getValue("envelope").jsonObject }

    private val instancePattern: Regex by lazy { Regex(envelopeSpec.pattern("instanceId")) }

    private val channelPattern: Regex by lazy { Regex(envelopeSpec.pattern("channel")) }

    private val messages: Map<String, MessageSpec> by lazy {
        bridge.getValue("messages").jsonArray.associate { el ->
            val m = el.jsonObject
            val type = m.getValue("type").jsonPrimitive.content
            type to MessageSpec(
                type = type,
                direction = m.getValue("direction").jsonPrimitive.content,
                after = m.getValue("after").jsonArray.map { it.jsonPrimitive.content },
                fields = m.getValue("payload").jsonObject.mapValues { it.value.jsonObject },
                exactlyOneOf = m["exactlyOneOf"]?.jsonArray?.map { it.jsonPrimitive.content }.orEmpty()
            )
        }
    }

    private val prefillKeys: Set<String> by lazy {
        standardFields.getValue("prefillKeys").jsonArray.map { it.jsonPrimitive.content }.toSet()
    }

    private val genderValues: Set<String> by lazy {
        standardFields.getValue("genderOptions").jsonArray.map {
            it.jsonObject.getValue("value").jsonPrimitive.content
        }.toSet()
    }

    /** The contract's value lists a field spec may name (`itemsFrom`, `keysFrom`). */
    private fun list(name: String): Set<String>? = when (name) {
        "prefillKeys" -> prefillKeys
        else -> null
    }

    fun spec(type: String): MessageSpec? = messages[type]

    private fun JsonObject.pattern(key: String): String =
        getValue(key).jsonObject.getValue("pattern").jsonPrimitive.content

    private fun JsonPrimitive.int(): Int = intOrNull ?: throw IllegalStateException("not an int")

    /**
     * The first payload field of [spec] that [payload] breaks (a contract field name, never a value
     * the sender chose), or null when the payload is valid. An unknown field is reported as
     * [UNKNOWN_FIELD], not by its name.
     */
    internal fun firstPayloadFault(spec: MessageSpec, payload: JsonObject): String? {
        for (key in payload.keys) {
            if (key !in spec.fields) return UNKNOWN_FIELD
        }
        for ((name, fieldSpec) in spec.fields) {
            val value = payload[name]
            // `presentWhen`: the field is present exactly when another field holds one of the listed values.
            val presentWhen = fieldSpec["presentWhen"]?.jsonObject
            if (presentWhen != null) {
                val wanted = presentWhen.all { (other, values) ->
                    val actual = payload[other].let { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }
                    values.jsonArray.any { it.jsonPrimitive.content == actual }
                }
                if (wanted != (value != null)) return name
            }
            if (value == null) {
                if (fieldSpec["required"]?.jsonPrimitive?.booleanOrNull == true) return name
                continue
            }
            if (!valid(fieldSpec, value, name)) return name
        }
        if (spec.exactlyOneOf.isNotEmpty() && spec.exactlyOneOf.count { it in payload } != 1) return EXACTLY_ONE_OF
        return null
    }

    private fun valid(spec: JsonObject, value: JsonElement, field: String): Boolean =
        when (spec.getValue("type").jsonPrimitive.content) {
            "string" -> value.stringOrNull()?.let { validString(spec, it) } ?: false
            "boolean" -> (value as? JsonPrimitive)?.let { !it.isString && it.booleanOrNull != null } ?: false
            "string_list" -> validStringList(spec, value)
            "string_map" -> validStringMap(spec, value, field)
            "https_url" -> value.stringOrNull()?.let { isHttpsUrl(it) } ?: false
            "timestamp" -> value.stringOrNull()?.let { parseRfc3339ToEpochMillis(it) != null } ?: false
            "object_list" -> validObjectList(spec, value)
            else -> false
        }

    private fun JsonElement.stringOrNull(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun codePoints(s: String): Int = s.codePointCount(0, s.length)

    private fun validString(spec: JsonObject, s: String): Boolean {
        spec["maxLength"]?.jsonPrimitive?.intOrNull?.let { if (codePoints(s) > it) return false }
        spec["pattern"]?.jsonPrimitive?.contentOrNull?.let { if (!Regex(it).matches(s)) return false }
        spec["enum"]?.jsonArray?.let { allowed -> if (allowed.none { it.jsonPrimitive.content == s }) return false }
        return true
    }

    private fun validStringList(spec: JsonObject, value: JsonElement): Boolean {
        val array = value as? JsonArray ?: return false
        val allowed = spec["itemsFrom"]?.jsonPrimitive?.contentOrNull?.let { list(it) ?: return false }
        return array.all { item ->
            val s = item.stringOrNull() ?: return@all false
            allowed == null || s in allowed
        }
    }

    private fun validStringMap(spec: JsonObject, value: JsonElement, field: String): Boolean {
        val map = value as? JsonObject ?: return false
        val allowed = spec["keysFrom"]?.jsonPrimitive?.contentOrNull?.let { list(it) ?: return false }
        val maxLength = spec["maxLength"]?.jsonPrimitive?.intOrNull
        return map.all { (key, v) ->
            val s = v.stringOrNull() ?: return@all false
            if (allowed != null && key !in allowed) return@all false
            if (maxLength != null && codePoints(s) > maxLength) return@all false
            // The one value with a closed set: gender is one of the catalog's options.
            !(field == "values" && key == "gender" && s !in genderValues)
        }
    }

    private fun validObjectList(spec: JsonObject, value: JsonElement): Boolean {
        val array = value as? JsonArray ?: return false
        val items = spec["items"]?.jsonObject ?: return false
        val seen = HashSet<String>()
        val uniqueBy = spec["uniqueBy"]?.jsonPrimitive?.contentOrNull
        for (el in array) {
            val obj = el as? JsonObject ?: return false
            if (obj.keys.any { it !in items }) return false
            for ((name, itemSpec) in items) {
                val v = obj[name]
                if (v == null) {
                    if (itemSpec.jsonObject["required"]?.jsonPrimitive?.booleanOrNull == true) return false
                    continue
                }
                if (!valid(itemSpec.jsonObject, v, name)) return false
            }
            if (uniqueBy != null) {
                val key = obj[uniqueBy]?.stringOrNull() ?: return false
                if (!seen.add(key)) return false
            }
        }
        return true
    }

    private fun isHttpsUrl(s: String): Boolean = try {
        val uri = java.net.URI(s)
        uri.isAbsolute && uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrEmpty()
    } catch (_: Exception) {
        false
    }

    internal fun validInstanceId(s: String): Boolean = instancePattern.matches(s)

    internal fun validChannel(s: String): Boolean = channelPattern.matches(s)

    internal const val UNKNOWN_FIELD = "unknown_field"

    /** The fault of a payload that breaks its message's `exactlyOneOf` (none or several of the fields). */
    internal const val EXACTLY_ONE_OF = "exactly_one_of"

    private const val CHANNEL_BYTES = 24

    private const val BASE64_URL = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"

    /** A fresh channel: 24 random bytes, base64url without padding (32 characters). */
    internal fun newChannel(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(CHANNEL_BYTES).also { random.nextBytes(it) }
        val out = StringBuilder(CHANNEL_BYTES / 3 * 4)
        var i = 0
        while (i < bytes.size) {
            val n = (bytes[i].toInt() and 0xFF shl 16) or
                (bytes[i + 1].toInt() and 0xFF shl 8) or
                (bytes[i + 2].toInt() and 0xFF)
            out.append(BASE64_URL[n shr 18 and 0x3F])
            out.append(BASE64_URL[n shr 12 and 0x3F])
            out.append(BASE64_URL[n shr 6 and 0x3F])
            out.append(BASE64_URL[n and 0x3F])
            i += 3
        }
        return out.toString()
    }
}

/**
 * The numbers of the shared contract the SDK acts on, read from the vendored JSON and never written
 * in code. An interface so a test can supply other numbers; the companion is the real contract.
 */
internal interface BridgeContract {
    /** How many forms may be loaded and hidden at once. */
    val maxHiddenPreparedForms: Int

    /** How long the app has to answer a value lookup, in milliseconds. */
    val prefillLookupTimeoutMs: Long

    /** The longest prefill value, in Unicode code points. */
    val prefillValueMaxLength: Int

    /** The `value` of each gender option of the catalog. */
    val genderOptions: Set<String>

    /** From starting to load the form page until a valid `bridge_ready` arrives, in milliseconds. */
    val bridgeReadyTimeoutMs: Long

    /** From sending `initialize` or `retry_prepare` until `prepared` or `prepare_failed`, in milliseconds. */
    val preparedTimeoutMs: Long

    /** From sending `activate` until `activated` or `prepare_failed`, in milliseconds. */
    val activatedTimeoutMs: Long

    /** From sending `prefill` until `prefill_applied`, in milliseconds. */
    val prefillAppliedTimeoutMs: Long

    /** The error code a missed handshake deadline ends in; the catalog says whether it is retryable. */
    val handshakeTimeoutErrorCode: String

    companion object : BridgeContract {
        override val maxHiddenPreparedForms: Int by lazy {
            BridgeProtocol.bridge.getValue("maxHiddenPreparedForms").jsonPrimitive.int()
        }

        override val prefillLookupTimeoutMs: Long by lazy {
            BridgeProtocol.bridge.getValue("prefillLookupTimeoutMs").jsonPrimitive.content.toLong()
        }

        override val prefillValueMaxLength: Int by lazy {
            val spec = checkNotNull(BridgeProtocol.spec("prefill")) { "missing prefill message" }
            spec.fields.getValue("values").getValue("maxLength").jsonPrimitive.int()
        }

        override val genderOptions: Set<String> by lazy {
            BridgeProtocol.standardFields.getValue("genderOptions").jsonArray.map {
                it.jsonObject.getValue("value").jsonPrimitive.content
            }.toSet()
        }

        override val bridgeReadyTimeoutMs: Long by lazy { long("bridgeReadyTimeoutMs") }

        override val preparedTimeoutMs: Long by lazy { long("preparedTimeoutMs") }

        override val activatedTimeoutMs: Long by lazy { long("activatedTimeoutMs") }

        override val prefillAppliedTimeoutMs: Long by lazy { long("prefillAppliedTimeoutMs") }

        override val handshakeTimeoutErrorCode: String by lazy {
            BridgeProtocol.bridge.getValue("handshakeTimeoutErrorCode").jsonPrimitive.content
        }

        private fun long(key: String): Long = BridgeProtocol.bridge.getValue(key).jsonPrimitive.content.toLong()

        private fun JsonPrimitive.int(): Int = intOrNull ?: throw IllegalStateException("not an int")
    }
}

/** A fresh bridge channel for one controller. */
internal fun newChannel(): String = BridgeProtocol.newChannel()

/** The outcome of [BridgeSession.receive]. */
internal sealed class Received {
    class Accepted(val type: String, val payload: JsonObject) : Received()

    /**
     * [reason] is a fixed string; it never carries any part of the refused message. [type] is the
     * contract's name of the refused message when its envelope was valid and the type is one the
     * contract defines (so a refused `bridge_ready` can end the form), else null.
     */
    class Refused(val reason: String, val type: String? = null) : Received()
}

/**
 * One bridge instance: the identity every message must carry and the set of message types
 * exchanged so far (sent and received), which the contract's `after` lists are checked against.
 * Not thread-safe; the controller drives it from one thread.
 */
internal class BridgeSession(
    private val instanceId: String,
    private val channel: String,
    /** The form's type: what the descriptor said; `activated` must say the same. */
    private val formType: FormExperienceType = FormExperienceType.LEAD_GENERATION
) {
    private val survey = formType == FormExperienceType.PREFERENCE_COLLECTOR

    init {
        require(BridgeProtocol.validInstanceId(instanceId)) { "bad_instance_id" }
        require(BridgeProtocol.validChannel(channel)) { "bad_channel" }
    }

    private val exchanged = HashSet<String>()

    /**
     * The contract's rule no `after` list can express: each `submitted` or `submit_failed` answers
     * one unanswered `submitting`, so a retry starts with a new `submitting`.
     */
    private var submissionUnanswered = false

    fun hasExchanged(type: String): Boolean = type in exchanged

    fun receive(text: String): Received {
        if (text.length > BridgeProtocol.maxMessageBytes ||
            text.toByteArray(Charsets.UTF_8).size > BridgeProtocol.maxMessageBytes
        ) {
            return Received.Refused("too_large")
        }
        // JSON (RFC 8259) requires a control character inside a string to be escaped; the parser is
        // lenient about it, so the raw form is refused here, as unparsable input.
        if (hasRawControlCharacter(text)) return Received.Refused("not_json")
        // The tree parser recurses on nested arrays; a deep one could overflow the stack (an Error the
        // catch below does not see) well within the byte limit, so depth is bounded before parsing.
        if (nestsDeeperThan(text, MAX_NESTING)) return Received.Refused("too_deep")
        val root = try {
            Json.parseToJsonElement(text)
        } catch (_: Exception) {
            return Received.Refused("not_json")
        }
        val envelope = root as? JsonObject ?: return Received.Refused("not_json")
        // Parsers disagree on a repeated key (first wins, last wins, or refuse), so the same bytes
        // could mean two messages on two platforms; the contract refuses it at any depth.
        if (hasRepeatedKey(text)) return Received.Refused("repeated_key")
        if (envelope.keys != ENVELOPE_KEYS) return Received.Refused("bad_envelope")
        val type = envelope["type"].asString() ?: return Received.Refused("bad_envelope")
        val id = envelope["instanceId"].asString()
        val chan = envelope["channel"].asString()
        val payload = envelope["payload"] as? JsonObject
        if (id == null || chan == null || payload == null ||
            !BridgeProtocol.validInstanceId(id) || !BridgeProtocol.validChannel(chan)
        ) {
            return Received.Refused("bad_envelope")
        }
        if (id != instanceId) return Received.Refused("wrong_instance")
        if (chan != channel) return Received.Refused("wrong_channel")
        val spec = BridgeProtocol.spec(type)
        if (spec == null || spec.direction != RUNTIME_TO_APP) return Received.Refused("unknown_type")
        BridgeProtocol.firstPayloadFault(spec, payload)?.let { return Received.Refused("bad_payload:$it", type) }
        if (spec.after.isNotEmpty() &&
            spec.after.none { it in exchanged }
        ) {
            return Received.Refused("out_of_order", type)
        }
        typeFault(type, payload)?.let { return Received.Refused(it, type) }
        when (type) {
            SUBMITTING -> submissionUnanswered = true

            SUBMITTED, SUBMIT_FAILED -> {
                if (!submissionUnanswered) return Received.Refused("out_of_order")
                submissionUnanswered = false
            }
        }
        exchanged += type
        return Received.Accepted(type, payload)
    }

    /**
     * The envelope for an app-to-runtime message, as JSON text. Values are JSON-escaped data. Throws
     * [IllegalArgumentException] naming the reason (never a value) when the type or payload breaks
     * the contract, or when the message would go out before a message its `after` list names.
     */
    fun encode(type: String, payload: JsonObject): String {
        val spec = BridgeProtocol.spec(type)
        require(spec != null && spec.direction == APP_TO_RUNTIME) { "unknown_type" }
        BridgeProtocol.firstPayloadFault(spec, payload)?.let { throw IllegalArgumentException("bad_payload:$it") }
        require(spec.after.isEmpty() || spec.after.any { it in exchanged }) { "out_of_order" }
        // A survey exchanges no prefill; a lead form still shows itself only after prefill_applied.
        require(!(survey && type == PREFILL)) { "not_for_form_type" }
        require(survey || type != BECAME_VISIBLE || PREFILL_APPLIED in exchanged) { "out_of_order" }
        val text = buildJsonObject {
            put("type", type)
            put("instanceId", instanceId)
            put("channel", channel)
            put("payload", payload)
        }.toString()
        // The serialized envelope (escapes included) must fit the limit the receiver applies.
        require(text.toByteArray(Charsets.UTF_8).size <= BridgeProtocol.maxMessageBytes) { "too_large" }
        exchanged += type
        return text
    }

    /**
     * True when arrays and objects in [text] nest deeper than [limit], counting only brackets outside
     * strings. Never throws; malformed input is left to the parser.
     */
    private fun nestsDeeperThan(text: String, limit: Int): Boolean {
        var depth = 0
        var inString = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                when (c) {
                    '\\' -> i++
                    '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '[', '{' -> if (++depth > limit) return true
                    ']', '}' -> depth--
                }
            }
            i++
        }
        return false
    }

    /**
     * True when a quoted string in [text] holds an unescaped control character (U+0000 to U+001F).
     * Tolerates malformed input: it never throws, the parser decides what is valid JSON.
     */
    private fun hasRawControlCharacter(text: String): Boolean {
        var inString = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                when {
                    c == '\\' -> i++
                    c == '"' -> inString = false
                    c < ' ' -> return true
                }
            } else if (c == '"') {
                inString = true
            }
            i++
        }
        return false
    }

    /**
     * True when any object in [text] (already parsed as JSON) repeats a key, compared after decoding
     * escapes, so `"type"` and `"\u0074ype"` are the same key.
     */
    private fun hasRepeatedKey(text: String): Boolean {
        class Frame(val isObject: Boolean) {
            val keys = HashSet<String>()
            var expectKey = isObject
        }
        val stack = ArrayDeque<Frame>()
        var i = 0
        while (i < text.length) {
            when (text[i]) {
                '{' -> stack.addLast(Frame(isObject = true))

                '[' -> stack.addLast(Frame(isObject = false))

                '}', ']' -> stack.removeLastOrNull()

                ',' -> stack.lastOrNull()?.let { if (it.isObject) it.expectKey = true }

                '"' -> {
                    val sb = StringBuilder()
                    i++
                    while (text[i] != '"') {
                        if (text[i] == '\\') {
                            i++
                            when (val e = text[i]) {
                                'u' -> {
                                    sb.append(text.substring(i + 1, i + 5).toInt(16).toChar())
                                    i += 4
                                }

                                'b' -> sb.append('\b')

                                'f' -> sb.append('\u000C')

                                'n' -> sb.append('\n')

                                'r' -> sb.append('\r')

                                't' -> sb.append('\t')

                                else -> sb.append(e)
                            }
                        } else {
                            sb.append(text[i])
                        }
                        i++
                    }
                    val top = stack.lastOrNull()
                    if (top != null && top.isObject && top.expectKey) {
                        if (!top.keys.add(sb.toString())) return true
                        top.expectKey = false
                    }
                }
            }
            i++
        }
        return false
    }

    private fun JsonElement?.asString(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    /**
     * What the catalog alone cannot say, per form type: `activated` names this form's type (absent
     * means Lead Generation); a survey exchanges no prefill; its receipt is a `responseId`, a lead's a
     * `leadId`; step tracking (`step_event`, `form_stage_reach`) belongs to surveys only. A fixed
     * reason, or null when the message fits this form.
     */
    private fun typeFault(type: String, payload: JsonObject): String? = when (type) {
        ACTIVATED -> {
            val named = payload["formType"].asString() ?: FormExperienceType.LEAD_GENERATION.wireName
            if (named != formType.wireName) "wrong_form_type" else null
        }

        PREFILL_APPLIED -> if (survey) "not_for_form_type" else null

        SUBMITTED -> if (survey == (RESPONSE_ID in payload)) null else "wrong_receipt"

        STEP_EVENT -> if (survey) null else "not_for_form_type"

        EVENT -> if (!survey && payload["name"].asString() == FORM_STAGE_REACH) "not_for_form_type" else null

        else -> null
    }

    private companion object {
        const val RUNTIME_TO_APP = "runtime_to_app"
        const val APP_TO_RUNTIME = "app_to_runtime"
        const val SUBMITTING = "submitting"
        const val SUBMITTED = "submitted"
        const val SUBMIT_FAILED = "submit_failed"
        const val ACTIVATED = "activated"
        const val PREFILL = "prefill"
        const val PREFILL_APPLIED = "prefill_applied"
        const val BECAME_VISIBLE = "became_visible"
        const val STEP_EVENT = "step_event"
        const val EVENT = "event"
        const val FORM_STAGE_REACH = "form_stage_reach"
        const val RESPONSE_ID = "responseId"
        val ENVELOPE_KEYS = setOf("type", "instanceId", "channel", "payload")

        /** Far above the contract's deepest message (envelope, payload, a list, its items). */
        const val MAX_NESTING = 32
    }
}
