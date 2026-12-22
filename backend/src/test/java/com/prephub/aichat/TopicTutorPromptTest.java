package com.prephub.aichat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TopicTutorPromptTest {

    @Test void promptContainsTopicFocusAndMode() {
        String p = TopicTutorPrompt.system("Kafka", "consumer rebalancing", "DEEP_DIVE", "a Java dev");
        assertTrue(p.contains("\"Kafka\""));
        assertTrue(p.contains("consumer rebalancing"));
        assertTrue(p.contains("MODE: DEEP DIVE"));
        assertTrue(TopicTutorPrompt.system("Java", null, "INTERVIEW", "x").contains("INTERVIEW DRILL"));
    }

    @Test void titleIsTrimmed() {
        assertEquals("New conversation", TopicTutorPrompt.title("  "));
        assertTrue(TopicTutorPrompt.title("a".repeat(200)).length() <= 70);
    }

    @Test void depthNormalised() {
        assertEquals("DEEP_DIVE", AiChatService.depth("weird"));
        assertEquals("STANDARD", AiChatService.depth("standard"));
    }
}
