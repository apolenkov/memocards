package org.apolenkov.application.views.auth.utils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests for PasswordValidator utility class.
 * Tests password security validation logic.
 */
@DisplayName("PasswordValidator Tests")
class PasswordValidatorTest {

    private static final String INVALID_PASSWORD_MESSAGE =
            "Password must be at least 8 characters, contain letters and digits, and use at most 72 UTF-8 bytes";

    @Test
    @DisplayName("Should throw exception when trying to instantiate")
    void shouldThrowExceptionWhenInstantiating() throws Exception {
        final var constructor = PasswordValidator.class.getDeclaredConstructor();
        constructor.setAccessible(true);

        assertThatThrownBy(constructor::newInstance)
                .isInstanceOf(ReflectiveOperationException.class)
                .hasCauseInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("Should accept valid password with letters and digits")
    void shouldAcceptValidPasswordWithLettersAndDigits() {
        assertThat(PasswordValidator.isInvalid("password123")).isFalse();
    }

    @Test
    @DisplayName("Should accept password with mixed case")
    void shouldAcceptPasswordWithMixedCase() {
        assertThat(PasswordValidator.isInvalid("PassWord123")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"password1", "12345678a", "abcd1234", "Test1234", "MyPass99"})
    @DisplayName("Should accept various valid password formats")
    void shouldAcceptVariousValidPasswordFormats(final String password) {
        assertThat(PasswordValidator.isInvalid(password)).isFalse();
    }

    @Test
    @DisplayName("Should reject null password")
    void shouldRejectNullPassword() {
        assertThat(PasswordValidator.isInvalid(null)).isTrue();
    }

    @Test
    @DisplayName("Should reject password shorter than 8 characters")
    void shouldRejectShortPassword() {
        assertThat(PasswordValidator.isInvalid("pass1")).isTrue();
    }

    @Test
    @DisplayName("Should reject password with only letters")
    void shouldRejectPasswordWithOnlyLetters() {
        assertThat(PasswordValidator.isInvalid("passwordonly")).isTrue();
    }

    @Test
    @DisplayName("Should reject password with only digits")
    void shouldRejectPasswordWithOnlyDigits() {
        assertThat(PasswordValidator.isInvalid("12345678")).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"short", "abc", "12345", "1234567", "letters", "LETTERS"})
    @DisplayName("Should reject various invalid password formats")
    void shouldRejectVariousInvalidPasswordFormats(final String password) {
        assertThat(PasswordValidator.isInvalid(password)).isTrue();
    }

    @Test
    @DisplayName("Should not throw exception for valid password")
    void shouldNotThrowExceptionForValidPassword() {
        assertThatNoException().isThrownBy(() -> PasswordValidator.validateOrThrow("password123"));
    }

    @Test
    @DisplayName("Should throw exception for null password")
    void shouldThrowExceptionForNullPassword() {
        assertThatThrownBy(() -> PasswordValidator.validateOrThrow(null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(INVALID_PASSWORD_MESSAGE);
    }

    @Test
    @DisplayName("Should throw exception for short password")
    void shouldThrowExceptionForShortPassword() {
        assertThatThrownBy(() -> PasswordValidator.validateOrThrow("pass1"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(INVALID_PASSWORD_MESSAGE);
    }

    @Test
    @DisplayName("Should throw exception for password without digits")
    void shouldThrowExceptionForPasswordWithoutDigits() {
        assertThatThrownBy(() -> PasswordValidator.validateOrThrow("passwordonly"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(INVALID_PASSWORD_MESSAGE);
    }

    @Test
    @DisplayName("Should throw exception for password without letters")
    void shouldThrowExceptionForPasswordWithoutLetters() {
        assertThatThrownBy(() -> PasswordValidator.validateOrThrow("12345678"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(INVALID_PASSWORD_MESSAGE);
    }

    @Test
    @DisplayName("Should accept exactly 8 character password")
    void shouldAcceptExactlyEightCharacterPassword() {
        assertThat(PasswordValidator.isInvalid("pass1234")).isFalse();
    }

    @Test
    @DisplayName("Should reject exactly 7 character password")
    void shouldRejectSevenCharacterPassword() {
        assertThat(PasswordValidator.isInvalid("pass123")).isTrue();
    }

    @Test
    @DisplayName("Should accept 72 ASCII bytes and reject 73")
    void shouldEnforceAsciiByteLimit() {
        final String password = "a".repeat(71) + "1";
        assertThat(PasswordValidator.isInvalid(password)).isFalse();
        assertThat(PasswordValidator.isInvalid(password + "a")).isTrue();
    }

    @Test
    @DisplayName("Should count UTF-8 bytes for multibyte passwords")
    void shouldEnforceUtf8ByteLimit() {
        final String password = "\u00E9".repeat(35) + "a1";
        assertThat(PasswordValidator.isInvalid(password)).isFalse();
        assertThatThrownBy(() -> PasswordValidator.validateOrThrow(password + "a"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(INVALID_PASSWORD_MESSAGE);
    }
}
