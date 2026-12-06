package org.apolenkov.application.config.logging;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("LogFingerprint")
class LogFingerprintTest {

    @Test
    @DisplayName("Gives the same 12 hex characters for the same value and hides the value")
    void shouldBeStableShortAndOpaque() {
        final String fingerprint = LogFingerprint.of("user@example.com");

        assertThat(fingerprint).hasSize(12).matches("[0-9a-f]{12}");
        assertThat(LogFingerprint.of("user@example.com")).isEqualTo(fingerprint);
        assertThat(LogFingerprint.of("admin@example.com")).isNotEqualTo(fingerprint);
        assertThat(fingerprint).doesNotContain("user");
    }

    @Test
    @DisplayName("Returns a dash for a missing value")
    void shouldReturnDashForNull() {
        assertThat(LogFingerprint.of(null)).isEqualTo("-");
    }
}
