package com.admoai.sdk

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Feature: The shared latencyPair scenario judges the beacons an app sends
 *   As the SDK team reading a red cross-SDK run
 *   I want every way a beacon can lose or corrupt its latency pair to be named
 *   So that a wrong pair never passes and a good one never fails
 */
class LatencyPairCheckTest {

    private val served = "https://e.example/v1/tracking?e=TOKEN&t=imp"
    private val idA = "0b5f2a4e-1c3d-4e5f-8a9b-0c1d2e3f4a5b"
    private val idB = "1c6a3b5f-2d4e-4f60-9bac-1d2e3f405b6c"

    private fun withPair(url: String, latency: String, id: String) =
        "$url${if ('?' in url) '&' else '?'}sdk_decision_latency_ms=$latency&sdk_decision_request_id=$id"

    private fun check(vararg responses: LatencyResponse) = checkLatencyPair(responses.toList(), true, true, true)

    private fun response(vararg recorded: String) = LatencyResponse(listOf(served, served), recorded.toList())

    @Test
    fun `a good pair on every beacon of two responses passes`() {
        val failures = check(
            response(withPair(served, "123", idA), withPair(served, "123", idA)),
            response(withPair(served, "0", idB), withPair(served, "0", idB))
        )
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `a url without a query gets its pair after a question mark`() {
        val bare = "https://e.example/v1/tracking"
        val ok = LatencyResponse(listOf(bare), listOf(withPair(bare, "7", idA)))
        assertEquals(emptyList<String>(), check(ok))
    }

    @Test
    fun `a missing key is named`() {
        val r = response(served + "&sdk_decision_latency_ms=5", withPair(served, "5", idA))
        assertTrue(check(r).any { it.contains("does not end with") })
    }

    @Test
    fun `a repeated key is named`() {
        val twice = withPair(withPair(served, "5", idA), "5", idA)
        val r = LatencyResponse(listOf(served), listOf(twice))
        assertTrue(check(r).any { it.contains("sdk_decision_latency_ms appears 2 times") })
    }

    @Test
    fun `a negative or non-integer latency is named`() {
        for (bad in listOf("-1", "1.5", "01", "abc", "")) {
            val r = LatencyResponse(listOf(served), listOf(withPair(served, bad, idA)))
            assertTrue("latency '$bad'", check(r).any { it.contains("is not a decimal integer") })
        }
    }

    @Test
    fun `an uppercase or non v4 id is named`() {
        for (bad in listOf(idA.uppercase(), "0b5f2a4e-1c3d-1e5f-8a9b-0c1d2e3f4a5b", "not-a-uuid")) {
            val r = LatencyResponse(listOf(served), listOf(withPair(served, "5", bad)))
            assertTrue("id '$bad'", check(r).any { it.contains("is not a lowercase UUID v4") })
        }
    }

    @Test
    fun `a tampered token is named`() {
        val tampered = withPair("https://e.example/v1/tracking?e=TOKEN2&t=imp", "5", idA)
        val r = LatencyResponse(listOf(served), listOf(tampered))
        assertTrue(check(r).any { it.contains("never served") })
    }

    @Test
    fun `a mismatched pair within a response is named`() {
        val r = response(withPair(served, "5", idA), withPair(served, "6", idA))
        assertTrue(check(r).any { it.contains("different pairs") })
    }

    @Test
    fun `the same id across responses is named`() {
        val failures = check(
            response(withPair(served, "5", idA), withPair(served, "5", idA)),
            response(withPair(served, "9", idA), withPair(served, "9", idA))
        )
        assertTrue(failures.any { it.contains("same request id") })
    }

    @Test
    fun `a beacon that never reached the wire is named`() {
        assertTrue(check(response(withPair(served, "5", idA))).any { it.contains("reached the wire") })
    }

    @Test
    fun `a served url ending in an ampersand compares equal to the beacon sent for it`() {
        val trailing = "https://t/v1/tracking?e=abc&"
        val recorded = "${trailing}sdk_decision_latency_ms=7&sdk_decision_request_id=$idA"
        assertEquals("https://t/v1/tracking?e=abc", withoutTimingValues(recorded))
        assertEquals(withoutTimingValues(trailing), withoutTimingValues(recorded))
        assertEquals(emptyList<String>(), check(LatencyResponse(listOf(trailing), listOf(recorded))))
    }

    @Test
    fun `beacons are counted as a multiset of what was served`() {
        val click = "https://e.example/v1/tracking?e=TOKEN&t=click"
        val r = LatencyResponse(
            listOf(served, click),
            listOf(withPair(served, "5", idA), withPair(served, "5", idA))
        )
        for (everyBeaconCarriesPair in listOf(true, false)) {
            val failures = checkLatencyPair(listOf(r), everyBeaconCarriesPair, true, true)
            assertTrue(
                "everyBeaconCarriesPair=$everyBeaconCarriesPair: $failures",
                failures.any {
                    it.contains("not the")
                }
            )
        }
    }

    @Test
    fun `every present expect value must be a boolean`() {
        fun expectJson(json: String) = Json.parseToJsonElement(json).jsonObject
        requireBooleanExpectations(
            "s",
            expectJson("""{"everyBeaconCarriesPair":true,"samePairWithinResponse":false}""")
        )
        requireBooleanExpectations("s", expectJson("{}"))
        for (bad in listOf("\"true\"", "1", "null", "[]")) {
            val error = runCatching {
                requireBooleanExpectations("s", expectJson("""{"everyBeaconCarriesPair":$bad}"""))
            }.exceptionOrNull()
            assertTrue("value $bad refused", error is AssertionError && error.message!!.contains("must be a boolean"))
        }
    }

    private val pair = "sdk_decision_latency_ms=5&sdk_decision_request_id=$idA"

    @Test
    fun `a doubled ampersand lost from the served url is refused`() {
        val servedUrl = "https://t/v1/tracking?e=T&&k=d"
        assertTrue(!isServedPlusPair("https://t/v1/tracking?e=T&k=d&$pair", servedUrl))
        val r = LatencyResponse(listOf(servedUrl), listOf("https://t/v1/tracking?e=T&k=d&$pair"))
        assertTrue(check(r).isNotEmpty())
    }

    @Test
    fun `an extra ampersand before the pair is refused`() {
        val servedUrl = "https://t/v1/tracking?e=abc"
        assertTrue(!isServedPlusPair("https://t/v1/tracking?e=abc&&$pair", servedUrl))
        assertTrue(check(LatencyResponse(listOf(servedUrl), listOf("$servedUrl&&$pair"))).isNotEmpty())
    }

    @Test
    fun `a served url ending in an ampersand gets the pair with no second ampersand`() {
        val servedUrl = "https://t/v1/tracking?e=abc&"
        assertTrue(isServedPlusPair("https://t/v1/tracking?e=abc&$pair", servedUrl))
        assertTrue(!isServedPlusPair("https://t/v1/tracking?e=abc&&$pair", servedUrl))
    }

    @Test
    fun `a fragment stays after the pair`() {
        val servedUrl = "https://t/v1/tracking?e=abc#sec"
        assertTrue(isServedPlusPair("https://t/v1/tracking?e=abc&$pair#sec", servedUrl))
        assertTrue(!isServedPlusPair("https://t/v1/tracking?e=abc#sec&$pair", servedUrl))
        val r = LatencyResponse(listOf(servedUrl), listOf("https://t/v1/tracking?e=abc&$pair#sec"))
        assertEquals(emptyList<String>(), check(r))
    }

    @Test
    fun `a served url without a query gets a question mark before the pair`() {
        assertTrue(isServedPlusPair("https://t/v1/tracking?$pair", "https://t/v1/tracking"))
        assertTrue(!isServedPlusPair("https://t/v1/tracking&$pair", "https://t/v1/tracking"))
    }

    @Test
    fun `a served url that already holds a timing key is sent unchanged`() {
        val held = "https://t/v1/tracking?e=abc&sdk_decision_latency_ms=1"
        assertTrue(isServedPlusPair(held, held))
        assertTrue(!isServedPlusPair("$held&$pair", held))
        assertTrue(!isServedPlusPair(withPair(held, "5", idA), held))
    }

    @Test
    fun `an appended pair with a value the SDK never sends is refused`() {
        val plain = "https://t/v1/tracking?e=abc"
        assertTrue(isServedPlusPair("$plain&$pair", plain))
        assertTrue(!isServedPlusPair("$plain&sdk_decision_latency_ms=-1&sdk_decision_request_id=$idA", plain))
        assertTrue(!isServedPlusPair("$plain&sdk_decision_latency_ms=5&sdk_decision_request_id=invalid", plain))
        val upper = idA.uppercase()
        assertTrue(!isServedPlusPair("$plain&sdk_decision_latency_ms=5&sdk_decision_request_id=$upper", plain))
    }
}
