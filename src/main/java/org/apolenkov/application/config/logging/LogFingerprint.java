package org.apolenkov.application.config.logging;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Short, stable fingerprints for log lines.
 * Lets log lines about the same session or user be linked without writing the session id or the email.
 */
public final class LogFingerprint {

    private static final int FINGERPRINT_BYTES = 6;
    private static final String NONE = "-";

    private LogFingerprint() {}

    /**
     * Returns the first 12 hex characters of the SHA-256 hash of a value.
     *
     * @param value text to fingerprint, such as a session id or a login name
     * @return the fingerprint, or "-" when the value is null
     */
    public static String of(final String value) {
        if (value == null) {
            return NONE;
        }
        try {
            final byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, FINGERPRINT_BYTES);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
