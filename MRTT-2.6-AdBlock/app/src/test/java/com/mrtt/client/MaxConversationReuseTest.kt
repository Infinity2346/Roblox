package com.mrtt.client

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MaxConversationReuseTest {
    @Test
    fun identifiesExpiredConversationAcrossServerErrorFormats() {
        assertTrue(isGoneMaxConversation("951", "expired"))
        assertTrue(isGoneMaxConversation("300", "conversation.not.found"))
        assertTrue(isGoneMaxConversation("300", "Conversation not found"))
        assertTrue(isGoneMaxConversation("300", "conversation_gone"))
        assertFalse(isGoneMaxConversation("300", "permission denied"))
    }
}
