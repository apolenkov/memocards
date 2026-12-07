package org.apolenkov.application.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("User email normalization")
class UserEmailTest {

    @Test
    @DisplayName("setEmail trims the address and writes it in lower case")
    void setEmailTrimsAndLowersCase() {
        final User user = new User();

        user.setEmail("  Mixed.Case@Example.COM \t");

        assertThat(user.getEmail()).isEqualTo("mixed.case@example.com");
    }

    @Test
    @DisplayName("The constructor normalizes the address in the same way")
    void constructorNormalizesAddress() {
        final User user = new User(1L, "Upper@Example.com", "Name");

        assertThat(user.getEmail()).isEqualTo("upper@example.com");
    }

    @Test
    @DisplayName("A blank address is still refused")
    void blankAddressIsRefused() {
        final User user = new User();

        assertThatThrownBy(() -> user.setEmail("   ")).isInstanceOf(IllegalArgumentException.class);
    }
}
