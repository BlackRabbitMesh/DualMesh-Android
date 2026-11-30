package com.dualmesh.hub

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class RepeaterPresentationTest {
    @Test fun traceHighlightsSurfaceRoundTripAndSnr() {
        val result = JSONObject().put("round_trip_ms", 842).put("snr", 12.5).put("pubkey_pre", "aabbcc")
        assertEquals(listOf(
            "Round trip" to "842 ms", "Path SNR" to "12.5 dB", "Peer prefix" to "aabbcc"
        ), repeaterHighlights(result))
    }

    @Test fun firmwareKeysAndHopCountsAreRecognized() {
        val result = JSONObject().put("SNR", 9).put("RSSI", -88).put("path_len", 2)
        assertEquals(listOf(
            "Path SNR" to "9 dB", "Path RSSI" to "-88 dBm", "Hops" to "2"
        ), repeaterHighlights(result))
    }

    @Test fun unstructuredResponsesHaveNoHighlights() {
        assertEquals(emptyList<Pair<String, String>>(), repeaterHighlights("waiting"))
    }
}
