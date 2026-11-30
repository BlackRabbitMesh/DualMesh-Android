package com.dualmesh.hub

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class TrafficExportTest {
    @Test fun csvIncludesHeadersAndEveryRetainedPacket() {
        val snapshot = JSONObject().put("packets", JSONArray()
            .put(JSONObject().put("id", 1).put("radio", "USA").put("kind", "text")
                .put("raw", "a,b").put("decoded", "hello \"world\""))
            .put(JSONObject().put("id", 2).put("radio", "Philly").put("kind", "advert")))
        val csv = trafficCsv(snapshot)
        val lines = csv.lines()
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("id,radio,kind,route,rssi,snr,path,decoded,raw,time"))
        assertTrue(lines[1].contains("\"a,b\""))
        assertTrue(lines[1].contains("\"hello \"\"world\"\"\""))
        assertTrue(lines[2].contains("Philly,advert"))
    }

    @Test fun emptyTrafficExportsHeadersOnly() {
        assertEquals(1, trafficCsv(JSONObject()).lines().size)
    }
}
