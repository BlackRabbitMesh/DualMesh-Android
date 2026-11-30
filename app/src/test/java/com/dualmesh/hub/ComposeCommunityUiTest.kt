package com.dualmesh.hub

import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ComposeCommunityUiTest {
    @Test fun botMutationPreservesEnabledStatesAndChannelScope() {
        val enabled = JSONObject().put("trigger", "!weather").put("reply", "Weather")
            .put("enabled", 1).put("channel", 0)
        val disabled = JSONObject().put("trigger", "!time").put("reply", "Time")
            .put("enabled", false).put("channel", JSONObject.NULL)
        val toggled = JSONObject().put("trigger", "!dice").put("reply", "Roll dice").put("enabled", true)
        val payload = botRulesPayload(listOf(enabled, disabled, toggled))
        assertTrue(payload.getJSONObject(0).getBoolean("enabled"))
        assertEquals(0, payload.getJSONObject(0).getInt("channel"))
        assertFalse(payload.getJSONObject(1).getBoolean("enabled"))
        assertTrue(payload.getJSONObject(1).isNull("channel"))
        assertTrue(payload.getJSONObject(2).getBoolean("enabled"))
        assertTrue(payload.getJSONObject(2).isNull("channel"))
    }

    @Test fun botShowsOnlyReportedChannelNames() {
        val channels = listOf(JSONObject().put("slot", 0).put("name", "Public"),
            JSONObject().put("slot", 1).put("name", ""), JSONObject().put("slot", 2).put("name", "#field"))
        assertEquals("Any channel", botChannelLabel(channels, -1))
        assertEquals("Public", botChannelLabel(channels, 0))
        assertEquals("Slot 1", botChannelLabel(channels, 1))
        assertEquals("#field", botChannelLabel(channels, 2))
        assertEquals("Slot 3", botChannelLabel(channels, 3))
    }

    @Test fun channelEditorMatchesServerValidationForNamesAndKeys() {
        assertTrue(validChannelFields("#field", ""))
        assertTrue(validChannelFields("Private", "0a".repeat(16)))
        assertFalse(validChannelFields("#", ""))
        assertFalse(validChannelFields("#field", "0a".repeat(16)))
        assertFalse(validChannelFields("Private", "invalid"))
        assertFalse(validChannelFields("Blank\u0000channel", "0a".repeat(16)))
        assertFalse(validChannelFields("#" + "é".repeat(16), ""))
    }

    @Test fun mapStylesUseTheNativeJsonLoaderForLocalModes() {
        val origin = "https://test.example:8080"
        listOf(1, 2, 3).forEach { base ->
            val style = mapStyle(origin, true, base)
            assertEquals(style, mapStyleBuilder(style).json)
            assertNull(mapStyleBuilder(style).uri)
        }
        val uri = mapStyle(origin, false, 0)
        assertEquals(uri, mapStyleBuilder(uri).uri)
        assertNull(mapStyleBuilder(uri).json)
    }

    @Test fun terminalAndMainScreensShareTheHubPalette() {
        assertEquals(Color(0xFF81E69D), hubColors(true).primary)
        assertEquals(Color(0xFF236940), hubColors(false).primary)
        assertEquals(Color(0xFF101211), hubColors(true).background)
    }
}
