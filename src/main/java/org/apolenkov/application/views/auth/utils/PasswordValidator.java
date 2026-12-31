package org.apolenkov.application.views.auth.utils;

import java.nio.charset.StandardCharsets;
import org.apolenkov.application.domain.constants.BusinessConstants;

/**
 * Utility class for password validation operations.
 * Provides centralized password validation logic following security requirements.
 */
public final class PasswordValidator {

    private static final int BCRYPT_MAX_BYTES = 72;

    private PasswordValidator() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Checks if password does not meet security requirements.
     * Password must be at least {@value org.apolenkov.application.domain.constants.BusinessConstants#MIN_PASSWORD_LENGTH}
     * characters long and contain both letters and digits. BCrypt limits passwords to 72 UTF-8 bytes.
     *
     * @param password the password to validate
     * @return true if password is invalid, false if valid
     */
    public static boolean isInvalid(final String password) {
        if (password == null || password.length() < BusinessConstants.MIN_PASSWORD_LENGTH) {
            return true;
        }

        boolean hasLetter = false;
        boolean hasDigit = false;

        for (final char c : password.toCharArray()) {
            if (Character.isLetter(c)) {
                hasLetter = true;
            } else if (Character.isDigit(c)) {
                hasDigit = true;
            }

            if (hasLetter && hasDigit) {
                break;
            }
        }

        return !(hasLetter && hasDigit && password.getBytes(StandardCharsets.UTF_8).length <= BCRYPT_MAX_BYTES);
    }

    /**
     * Validates password and throws exception if invalid.
     * Used for backend validation with security requirements.
     *
     * @param password the password to validate
     * @throws IllegalArgumentException if password does not meet security requirements
     */
    public static void validateOrThrow(final String password) {
        if (isInvalid(password)) {
            throw new IllegalArgumentException("Password must be at least " + BusinessConstants.MIN_PASSWORD_LENGTH
                    + " characters, contain letters and digits, and use at most " + BCRYPT_MAX_BYTES + " UTF-8 bytes");
        }
    }
}
