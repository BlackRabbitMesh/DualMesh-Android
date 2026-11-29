package com.dualmesh.hub;

import com.jcraft.jsch.HostKeyRepository;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.net.URI;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
public class Build5Test {
    @Test public void presetMatchRequiresEveryReportedRadioSetting() throws Exception {
        JSONObject info=new JSONObject().put("radio_freq",906.8751).put("radio_bw",250)
                .put("radio_sf",10).put("radio_cr",5);
        JSONObject preset=new JSONObject().put("freq",906.875).put("bw",250).put("sf",10).put("cr",5);
        assertTrue(MainActivity.matchesRadioPreset(info,preset));
        assertFalse(MainActivity.matchesRadioPreset(info,preset.put("cr",6)));
        info.remove("radio_bw");
        assertFalse(MainActivity.matchesRadioPreset(info,preset.put("cr",5)));
    }
    @Test public void sshFingerprintIsPinnedAndRejectsChangedHost() throws Exception {
        byte[] expected={1,2,3};
        TerminalActivity.Fingerprint pins=new TerminalActivity.Fingerprint(TerminalActivity.Fingerprint.of(expected));
        assertEquals(HostKeyRepository.OK,pins.check("pi",expected));
        assertEquals(HostKeyRepository.CHANGED,pins.check("pi",new byte[]{3,2,1}));
        assertNotNull(pins.seen);
        TerminalActivity.Fingerprint probe=new TerminalActivity.Fingerprint("");
        assertEquals(HostKeyRepository.CHANGED,probe.check("pi",expected));
        assertEquals(TerminalActivity.Fingerprint.of(expected),probe.seen);
    }
    @Test public void updateAssetsRequireExactRepositoryAndUnambiguousChecksum() throws Exception {
        String tag="dualmesh-hub-build-5",asset=OfficialUpdates.APK;
        JSONObject release=new JSONObject().put("tag_name",tag).put("assets",new JSONArray().put(new JSONObject()
                .put("name",asset).put("browser_download_url","https://github.com/other/project/releases/download/"+tag+"/"+asset)));
        assertThrows(java.io.IOException.class,()->OfficialUpdates.asset(release,asset));
        assertFalse(OfficialUpdates.allowed(URI.create("http://github.com")));
        assertFalse(OfficialUpdates.allowed(URI.create("https://github.com.evil.example")));
        assertTrue(OfficialUpdates.allowed(URI.create("https://release-assets.githubusercontent.com/asset")));
        String row="a".repeat(64)+"  "+asset+"\n";
        assertEquals("a".repeat(64),OfficialUpdates.expectedHash(row,asset));
        assertThrows(java.io.IOException.class,()->OfficialUpdates.expectedHash(row+row,asset));
        assertEquals(5,OfficialUpdates.build(tag));
    }
}
