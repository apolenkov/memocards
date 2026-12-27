package org.apolenkov.application.model;

import java.util.Optional;
import org.apolenkov.application.domain.constants.BusinessConstants;

/**
 * Rule for the name that a person types at registration, shared by the form and the service.
 * Lengths are counted in code points, as the database column counts them.
 */
public final class PersonName {

    /** Letters, a symbol and a mark that draw nothing: Hangul fillers, blank Braille and the grapheme joiner. */
    private static final String BLANK_SYMBOLS = "\u115F\u1160\u3164\uFFA0\u2800\u034F";

    /** Why a name is refused. */
    public enum Problem {
        /** Nothing visible is typed. */
        MISSING,
        /** A line break, another control character or a forced text direction is inside the name. */
        CONTROL_CHARACTER,
        /** Fewer characters than a name needs. */
        TOO_SHORT,
        /** More characters than the account can keep. */
        TOO_LONG
    }

    private PersonName() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Removes spaces and invisible characters of every kind around the name and keeps those inside it.
     *
     * @param typed name as typed, may be null
     * @return the name to check and to store
     */
    public static String clean(final String typed) {
        if (typed == null) {
            return "";
        }
        int start = 0;
        int end = typed.length();
        while (start < end && isInvisible(typed.codePointAt(start))) {
            start += Character.charCount(typed.codePointAt(start));
        }
        while (end > start && isInvisible(typed.codePointBefore(end))) {
            end -= Character.charCount(typed.codePointBefore(end));
        }
        return typed.substring(start, end);
    }

    /**
     * Checks a cleaned name.
     *
     * @param name result of {@link #clean(String)}
     * @return the first problem, or empty when the name can be stored
     */
    public static Optional<Problem> problemOf(final String name) {
        if (name.codePoints().allMatch(symbol -> isInvisible(symbol) || isMark(symbol))) {
            return Optional.of(Problem.MISSING);
        }
        if (name.codePoints().anyMatch(PersonName::isControl)) {
            return Optional.of(Problem.CONTROL_CHARACTER);
        }
        final int length = name.codePointCount(0, name.length());
        if (length < BusinessConstants.NAME_MIN_LENGTH) {
            return Optional.of(Problem.TOO_SHORT);
        }
        return length > BusinessConstants.NAME_MAX_LENGTH ? Optional.of(Problem.TOO_LONG) : Optional.empty();
    }

    private static boolean isInvisible(final int symbol) {
        return Character.isWhitespace(symbol)
                || Character.isSpaceChar(symbol)
                || Character.getType(symbol) == Character.FORMAT
                || Character.getType(symbol) == Character.UNASSIGNED
                || isControl(symbol)
                || BLANK_SYMBOLS.indexOf(symbol) >= 0;
    }

    // An accent or a vowel point needs a letter to stand on
    private static boolean isMark(final int symbol) {
        return Character.getType(symbol) == Character.NON_SPACING_MARK
                || Character.getType(symbol) == Character.ENCLOSING_MARK;
    }

    // Half of a surrogate pair is no character, and the database refuses it
    private static boolean isControl(final int symbol) {
        return switch (Character.getType(symbol)) {
            case Character.CONTROL, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.SURROGATE ->
                true;
            default -> forcesDirection(symbol);
        };
    }

    private static boolean forcesDirection(final int symbol) {
        return symbol >= '\u202A' && symbol <= '\u202E' || symbol >= '\u2066' && symbol <= '\u2069';
    }
}
