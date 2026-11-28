package com.dualmesh.hub;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class HubClientTest {
    @Test public void validatesHttpsOrigin() {
        assertEquals("https://pi.example:8080", HubClient.origin(" https://PI.example:8080/ "));
        assertThrows(IllegalArgumentException.class, () -> HubClient.origin("http://pi"));
        assertThrows(IllegalArgumentException.class, () -> HubClient.origin("https://pi/map"));
        assertThrows(IllegalArgumentException.class, () -> HubClient.origin("https://user@pi"));
    }

    @Test public void syncNotifiesOnlyForNewMessagesAfterFirstSync() {
        assertFalse(HubClient.shouldNotify(-1, 100, true));
        assertFalse(HubClient.shouldNotify(100, 100, true));
        assertFalse(HubClient.shouldNotify(100, 101, false));
        assertTrue(HubClient.shouldNotify(100, 101, true));
    }

    @Test public void staleFixDoesNotBlockFreshFix() {
        assertTrue(HubClient.staleFix(1_000, 60_000));
        assertFalse(HubClient.staleFix(59_000, 60_000));
        assertTrue(HubClient.staleFix(99_000, 60_000));
    }

    @Test public void privateKeyPrefixRequiresUniqueMatch() throws Exception {
        String first = "123456" + "a".repeat(58);
        JSONArray contacts = new JSONArray().put(new JSONObject().put("key", first));
        assertEquals(first, Conversations.resolveKey(contacts, "123456"));
        contacts.put(new JSONObject().put("key", "123456" + "b".repeat(58)));
        assertEquals("123456", Conversations.resolveKey(contacts, "123456"));
    }
}
