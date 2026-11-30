package com.dualmesh.hub

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeAdministrationTest {
    @Test fun shippedPresetMatcherRequiresEveryReportedRadioSetting() {
        val reading = JSONObject().put("radio_freq", 906.8751).put("radio_bw", 250)
            .put("radio_sf", 10).put("radio_cr", 5)
        val preset = JSONObject().put("freq", 906.875).put("bw", 250).put("sf", 10).put("cr", 5)
        assertTrue(matchesPreset(reading, preset))
        val changed = JSONObject(preset.toString())
        changed.put("cr", 6)
        assertFalse(matchesPreset(reading, changed))
        val incomplete = JSONObject(reading.toString())
        incomplete.remove("radio_bw")
        assertFalse(matchesPreset(incomplete, preset))
    }
}
