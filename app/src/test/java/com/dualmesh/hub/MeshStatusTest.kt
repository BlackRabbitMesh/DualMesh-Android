package com.dualmesh.hub

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MeshStatusTest {
    @Test fun offlinePiDoesNotClaimReachability() {
        assertFalse(piReachable(null, null, false, false))
    }

    @Test fun anySuccessfulTransportMarksPiReachable() {
        assertTrue(piReachable(null, null, true, false))
        assertTrue(piReachable(null, null, false, true))
        assertTrue(piReachable(JSONObject(), null, false, false))
        assertTrue(piReachable(null, JSONObject(), false, false))
    }

    @Test fun monitorPayloadShapeDoesNotOverrideOtherTransports() {
        assertTrue(piReachable(null, JSONObject(), true, false))
    }

    @Test fun noiseFloorUsesTheSelectedRadioSignalBlock() {
        val radios = JSONObject().put("USA", JSONObject().put("signal", JSONObject().put("noise_floor", -121)))
        assertEquals("-121 dBm", radioNoiseFloor(radios, "USA"))
        assertEquals("Unavailable", radioNoiseFloor(radios, "Philly"))
    }
}
