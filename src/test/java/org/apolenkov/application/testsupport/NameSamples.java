package org.apolenkov.application.testsupport;

import java.util.stream.Stream;
import org.junit.jupiter.params.provider.Arguments;

/** Names that registration takes or refuses; the form and the service are checked with the same ones. */
public final class NameSamples {

    /** One character outside the basic plane: one code point, two Java chars. */
    public static final String RARE_LETTER = "\uD840\uDC00";

    private static final String MISSING = "Name is required";
    private static final String SHORT = "Name must be at least 2 characters";
    private static final String LONG = "Name must be at most 120 characters";
    private static final String CONTROL = "Name must be one line without control characters";

    private NameSamples() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Returns the typed names with the names that the account keeps.
     *
     * @return typed name and kept name
     */
    public static Stream<Arguments> accepted() {
        return Stream.of(
                Arguments.of("Al", "Al"),
                Arguments.of(" Ann Lee ", "Ann Lee"),
                Arguments.of("Anne-Marie O'Neil", "Anne-Marie O'Neil"),
                Arguments.of("Ann\u00A0Lee", "Ann\u00A0Lee"),
                // Hebrew with a vowel point at the end, Arabic
                Arguments.of(
                        "\u05E9\u05E8\u05D4 \u05DB\u05D4\u05DF\u05B8", "\u05E9\u05E8\u05D4 \u05DB\u05D4\u05DF\u05B8"),
                Arguments.of("\u0645\u062D\u0645\u062F", "\u0645\u062D\u0645\u062F"),
                // Joiners inside a word: Persian (U+200C) and Sinhala (U+200D)
                Arguments.of(
                        "\u0639\u0644\u06CC\u200C\u0631\u0636\u0627", "\u0639\u0644\u06CC\u200C\u0631\u0636\u0627"),
                Arguments.of("\u0DC1\u0DCA\u200D\u0DBB\u0DD3", "\u0DC1\u0DCA\u200D\u0DBB\u0DD3"),
                Arguments.of("\u00A0\u200B\u2003\uFEFFAnn\u200F\u0085\u3000\n", "Ann"),
                Arguments.of("\u3164Ann\u2800", "Ann"),
                Arguments.of("A".repeat(120), "A".repeat(120)),
                Arguments.of(RARE_LETTER.repeat(2), RARE_LETTER.repeat(2)),
                Arguments.of(RARE_LETTER.repeat(120), RARE_LETTER.repeat(120)),
                // Unassigned code points and U+034F go from the edges and do not count there
                Arguments.of("\u2065Ann\uFFF0", "Ann"),
                Arguments.of("\u034F" + "A".repeat(120), "A".repeat(120)),
                Arguments.of("A".repeat(120) + "\u034F", "A".repeat(120)),
                // U+034F between Hebrew points inside a word
                Arguments.of("\u05D0\u05B7\u034F\u05B0\u05D1", "\u05D0\u05B7\u034F\u05B0\u05D1"));
    }

    /**
     * Returns the names that nobody can register with.
     *
     * @return typed name and the message of the form
     */
    public static Stream<Arguments> refused() {
        return Stream.of(
                Arguments.of("", MISSING),
                Arguments.of("   ", MISSING),
                Arguments.of("\u00A0\u00A0", MISSING),
                Arguments.of("\u200B\u200B", MISSING),
                Arguments.of("\u007F\u007F", MISSING),
                Arguments.of("\u0085\u0085", MISSING),
                Arguments.of("\u200B\n\u00A0", MISSING),
                Arguments.of("\u200C\u200D", MISSING),
                Arguments.of("\u3164\u2800", MISSING),
                Arguments.of("\u0301\u0301", MISSING),
                Arguments.of("Ann\nLee", CONTROL),
                Arguments.of("Ann\tLee", CONTROL),
                Arguments.of("Ann\u0085Lee", CONTROL),
                Arguments.of("Ann\u007FLee", CONTROL),
                Arguments.of("Ann\u2028Lee", CONTROL),
                Arguments.of("Ann\u202ELee", CONTROL),
                Arguments.of("Ann\uD840Lee", CONTROL),
                Arguments.of(" A ", SHORT),
                Arguments.of("A\u200B", SHORT),
                Arguments.of(RARE_LETTER, SHORT),
                Arguments.of("A".repeat(121), LONG),
                Arguments.of(RARE_LETTER.repeat(121), LONG),
                Arguments.of("\u2065\u2065", MISSING),
                Arguments.of("\uFFF0\uFFF0", MISSING),
                Arguments.of("\uDB40\uDC00\uDB40\uDC00", MISSING),
                Arguments.of("\u034FA", SHORT),
                Arguments.of("A\u034F", SHORT));
    }
}
