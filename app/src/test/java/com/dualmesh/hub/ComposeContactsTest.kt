package com.dualmesh.hub

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeContactsTest {
    private fun node(hidden: Any?): MeshNode {
        val data = JSONObject().put("key", "ab".repeat(32)).put("name", "Node")
        if (hidden != null) data.put("hidden", hidden)
        return MeshNode(Radio.USA, data)
    }

    @Test fun hiddenContactsCannotStartNewConversations() {
        assertFalse(canStartConversation(node(1)))
        assertTrue(canStartConversation(node(0)))
        assertTrue(canStartConversation(node(null)))
        assertTrue(canStartConversation(node("not-a-number")))
    }

    @Test fun hiddenMarkerIsOnlyShownForHiddenContacts() {
        assertEquals(" · Hidden", hiddenSuffix(node(1)))
        assertEquals("", hiddenSuffix(node(0)))
        assertEquals("", hiddenSuffix(node(null)))
    }
}
