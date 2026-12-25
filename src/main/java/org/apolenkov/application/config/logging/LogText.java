package org.apolenkov.application.config.logging;

/**
 * Makes text that came from a request safe to write into one log line.
 * Control characters and line separators become underscores, so a caller cannot start a fake log line,
 * and long values are cut.
 */
public final class LogText {

    private static final int MAX_LENGTH = 120;
    private static final int LINE_SEPARATOR = 0x2028;
    private static final int PARAGRAPH_SEPARATOR = 0x2029;

    /**
     * Cleans a request value for logging.
     *
     * @param value text taken from a request; may be null
     * @return the text without control characters, cut to {@value #MAX_LENGTH} characters, or null
     */
    public static String clean(final String value) {
        if (value == null) {
            return null;
        }
        // Cut first, so a long value from an unauthenticated caller is never scanned and copied in full.
        // The replacement below swaps one character for one, so cutting before it gives the same result,
        // and calling replaceAll stays the form the CodeQL log-injection query recognizes as a sanitizer.
        final boolean tooLong = value.length() > MAX_LENGTH;
        // Cut before a surrogate pair, so half of an emoji never stays in front of "...".
        final int limit =
                tooLong && Character.isHighSurrogate(value.charAt(MAX_LENGTH - 1)) ? MAX_LENGTH - 1 : MAX_LENGTH;
        final String limited = tooLong ? value.substring(0, limit) : value;
        final String singleLine = limited.replaceAll("[\\r\\n\\u2028\\u2029]", "_");
        final StringBuilder out = new StringBuilder(singleLine.length() + 3);
        singleLine.codePoints().forEach(codePoint -> {
            final boolean unsafe = Character.isISOControl(codePoint)
                    || codePoint == LINE_SEPARATOR
                    || codePoint == PARAGRAPH_SEPARATOR;
            out.appendCodePoint(unsafe ? '_' : codePoint);
        });
        if (tooLong) {
            out.append("...");
        }
        return out.toString();
    }

    /**
     * Copies an exception for logging: the stack stays, the messages of it and of its causes are cleaned.
     * Logback prints the message of a passed exception as it is, line breaks included.
     *
     * @param error the exception to log; may be null
     * @return a copy that is safe to pass to a logger, or null
     */
    public static Throwable clean(final Throwable error) {
        if (error == null) {
            return null;
        }
        final Throwable copy =
                new Throwable(error.getClass().getName() + ": " + clean(error.getMessage()), clean(error.getCause()));
        copy.setStackTrace(error.getStackTrace());
        return copy;
    }

    /**
     * Private constructor to prevent instantiation.
     */
    private LogText() {
        // Utility class - prevent instantiation
    }
}
