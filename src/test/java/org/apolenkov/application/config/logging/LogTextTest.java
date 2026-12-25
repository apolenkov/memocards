package org.apolenkov.application.config.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("LogText")
class LogTextTest {

    @Test
    @DisplayName("Should replace line breaks so a caller cannot forge a log line")
    void shouldReplaceLineBreaks() {
        assertEquals("x_2026-12-06 ERROR fake", LogText.clean("x\n2026-12-06 ERROR fake"));
        assertEquals("a_b_c", LogText.clean("a\rb\tc"));
        assertEquals("a_b_c", LogText.clean("a\u2028b\u2029c"));
    }

    @Test
    @DisplayName("Should keep ordinary text, including non-Latin letters")
    void shouldKeepOrdinaryText() {
        assertEquals("deck/12", LogText.clean("deck/12"));
        assertEquals("Яблоко", LogText.clean("Яблоко"));
    }

    @Test
    @DisplayName("Should cut long values")
    void shouldCutLongValues() {
        final String cleaned = LogText.clean("a".repeat(500));

        assertTrue(cleaned.length() < 130);
        assertTrue(cleaned.endsWith("..."));
        assertFalse(LogText.clean("a".repeat(120)).endsWith("..."));
    }

    @Test
    @DisplayName("Should not cut a surrogate pair in half when cutting")
    void shouldNotCutSurrogatePairInHalf() {
        // An emoji occupies index 119 and 120: cutting at MAX_LENGTH - 1 keeps either the whole pair or neither.
        final String value = "a".repeat(119) + "\uD83D\uDE00";
        final String cleaned = LogText.clean(value);

        assertEquals("a".repeat(119) + "...", cleaned);
        assertTrue(
                cleaned.chars().noneMatch(c -> Character.getType(c) == Character.SURROGATE),
                "no half of a pair left: " + cleaned);
    }

    @Test
    @DisplayName("Should keep a surrogate pair that ends exactly at the limit")
    void shouldKeepSurrogatePairAtTheLimit() {
        final String value = "a".repeat(118) + "\uD83D\uDE00";

        assertEquals(value, LogText.clean(value));
    }

    @Test
    @DisplayName("Should accept null")
    void shouldAcceptNull() {
        assertNull(LogText.clean((String) null));
    }

    @Test
    @DisplayName("Should clean the messages of an exception and of its cause and keep both stacks")
    void shouldCleanExceptionAndKeepStack() {
        final Throwable cause = new IllegalArgumentException("inner\r\nline");
        final Throwable error = new IllegalStateException("outer\nline", cause);

        final Throwable cleaned = LogText.clean(error);

        assertEquals("java.lang.IllegalStateException: outer_line", cleaned.getMessage());
        assertEquals(
                "java.lang.IllegalArgumentException: inner__line",
                cleaned.getCause().getMessage());
        assertEquals(error.getStackTrace()[0], cleaned.getStackTrace()[0]);
        assertEquals(cause.getStackTrace()[0], cleaned.getCause().getStackTrace()[0]);
        assertNull(LogText.clean((Throwable) null));
    }
}
