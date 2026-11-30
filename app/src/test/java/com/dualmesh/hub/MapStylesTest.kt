package com.dualmesh.hub

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MapStylesTest {
    @Test fun onlineStyleRemainsTheDefault() {
        assertEquals("https://tiles.openfreemap.org/styles/liberty", mapStyleUri(false))
        assertEquals("https://tiles.openfreemap.org/styles/dark", mapStyleUri(true))
        assertEquals(mapStyleUri(false), mapStyle("https://pi.example:8443", false, 0))
    }

    @Test fun localTilesUseThePairedPiOrigin() {
        val style = JSONObject(localTileStyle("https://10.109.146.5:8080/"))
        val source = style.getJSONObject("sources").getJSONObject("local-pi")
        assertEquals("raster", source.getString("type"))
        assertEquals("https://10.109.146.5:8080/tiles/{z}/{x}/{y}.png",
            source.getJSONArray("tiles").getString(0))
        val layer = style.getJSONArray("layers").getJSONObject(0)
        assertEquals("local-pi", layer.getString("source"))
    }

    @Test fun invalidOriginsNeverReachTheMap() {
        val style = JSONObject(localTileStyle("http://pi.example:8443"))
        assertFalse(style.getJSONObject("sources").has("local-pi"))
        assertEquals(emptyMapStyle(), style.toString())
    }

    @Test fun meshOnlyBaseRemovesTheBasemap() {
        val style = JSONObject(mapStyle("https://pi.example:8443", false, 2))
        assertFalse(style.getJSONObject("sources").has("local-pi"))
        assertEquals(0, style.getJSONArray("layers").length())
    }
}
