package org.apolenkov.application.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Password reset token")
class PasswordResetTokenTest {

    private static final long USER_ID = 7L;
    private static final String VALUE = "from-the-mail";

    @Test
    @DisplayName("A fresh token of a user is valid")
    void freshTokenIsValid() {
        final PasswordResetToken token = token(USER_ID, 1);

        assertThat(token.isExpired()).isFalse();
        assertThat(token.isValid()).isTrue();
    }

    @Test
    @DisplayName("An expired token, a used one and one without a user are not valid")
    void spentTokenIsNotValid() {
        final PasswordResetToken used = token(USER_ID, 1);
        used.setUsed(true);

        assertThat(token(USER_ID, -1).isExpired()).isTrue();
        assertThat(token(USER_ID, -1).isValid()).isFalse();
        assertThat(used.isValid()).isFalse();
        assertThat(token(0L, 1).isValid()).isFalse();
    }

    @Test
    @DisplayName("The secret value never appears in the text form")
    void textHidesValue() {
        assertThat(token(USER_ID, 1)).asString().contains("[HIDDEN]").doesNotContain(VALUE);
        assertThat(new PasswordResetToken()).asString().contains("token='null'");
    }

    @Test
    @DisplayName("Two tokens are the same when their numbers are")
    void equalityFollowsId() {
        final PasswordResetToken first = withId(1L);

        assertThat(first)
                .isEqualTo(first)
                .isEqualTo(withId(1L))
                .hasSameHashCodeAs(withId(1L))
                .isNotEqualTo(withId(2L))
                .isNotEqualTo(null)
                .isNotEqualTo(VALUE);
    }

    private static PasswordResetToken withId(final long tokenId) {
        final PasswordResetToken token = token(USER_ID, 1);
        token.setId(tokenId);
        return token;
    }

    private static PasswordResetToken token(final long userId, final int hoursLeft) {
        return new PasswordResetToken(
                VALUE, userId, LocalDateTime.now(ZoneId.systemDefault()).plusHours(hoursLeft));
    }
}
