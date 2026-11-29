package com.dualmesh.hub

import org.junit.Assert.assertEquals
import org.junit.Test

class ComposeChatOrderTest {
    @Test fun sortsEmptyAndPopulatedThreadsAcrossRadios() {
        val usa = ChatRow(ThreadRef(Radio.USA, "channel:0"), Conversations.Thread(true, "0", "Public"), false, true)
        val philly = ChatRow(ThreadRef(Radio.Philly, "channel:0"), Conversations.Thread(true, "0", "Public"), false, true)
        philly.thread.messages += Conversations.Message(1L, 100L, "A message", "", false, "", "")
        assertEquals(listOf(philly, usa), listOf(usa, philly).sortedWith(chatOrder { false }))
        assertEquals(listOf(usa, philly), listOf(philly, usa).sortedWith(chatOrder { it.radio == Radio.USA }))
    }
}
