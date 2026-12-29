package com.xreatlabs.xdiscordultimate.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChatFilterTest {

    private final ChatFilter filter = new ChatFilter(
        List.of("ass", "dick", "fuck", "bast*", "привет", "regex:\\b(s+h+i+t+)\\b"), entry -> fail(entry));

    @ParameterizedTest
    @ValueSource(strings = {"glass", "the grass is green", "pass me that", "Dickens", "assassin", "assess", "asset", "dictionary", "приветствую", "hello"})
    void allowsWordsThatContainABlockedWord(String message) {
        assertFalse(filter.matches(message));
    }

    @ParameterizedTest
    @ValueSource(strings = {"ass", "you ASS!", "what an ass.", "&cass", "a&ass", "fucking", "FUCKER!", "fucks", "asses", "bastard", "Привет", "oh sshhiitt no"})
    void blocksWholeWordsWildcardsAndRegex(String message) {
        assertTrue(filter.matches(message));
    }

    @Test
    void reportsInvalidRegexAndKeepsTheRest() {
        List<String> invalid = new ArrayList<>();
        ChatFilter partial = new ChatFilter(List.of("regex:(", "", "bad"), invalid::add);
        assertEquals(List.of("regex:("), invalid);
        assertTrue(partial.matches("bad"));
    }

    @Test
    void rejectsAnEmptyExpression() {
        java.util.List<String> invalid = new java.util.ArrayList<>();
        assertFalse(new ChatFilter(java.util.List.of("regex:", "regex:  "), invalid::add).matches("hello"));
        assertEquals(2, invalid.size());
    }
}
