package org.apolenkov.application.service.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.domain.port.PasswordResetTokenRepository;
import org.apolenkov.application.domain.usecase.PasswordResetUseCase;
import org.apolenkov.application.domain.usecase.RegistrationUseCase;
import org.apolenkov.application.model.PasswordResetToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Checks on PostgreSQL that a reset token changes the password only once, also when two requests race.
 */
@DisplayName("Password reset integration tests")
class PasswordResetIntegrationTest extends BaseIntegrationTest {

    private static final String OLD_PASSWORD = "Old-passw0rd";
    private static final String FIRST_PASSWORD = "First-passw0rd";
    private static final String SECOND_PASSWORD = "Second-password1";

    @Autowired
    private PasswordResetUseCase passwordResetUseCase;

    @Autowired
    private PasswordResetTokenRepository tokenRepository;

    @Autowired
    private RegistrationUseCase registrationUseCase;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("A token resets the password once and is refused the second time")
    void tokenWorksOnce() {
        final String email = newEmail();
        final String token = createUserWithToken(email);

        assertThat(passwordResetUseCase.resetPassword(token, FIRST_PASSWORD)).isTrue();
        assertThat(passwordResetUseCase.resetPassword(token, SECOND_PASSWORD)).isFalse();

        assertThat(passwordEncoder.matches(FIRST_PASSWORD, storedHash(email))).isTrue();
    }

    @Test
    @DisplayName("Of two concurrent resets with one token exactly one succeeds")
    void onlyOneConcurrentResetWins() throws Exception {
        final String email = newEmail();
        final String token = createUserWithToken(email);
        final CountDownLatch ready = new CountDownLatch(2);
        final CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            final Future<Boolean> first = pool.submit(() -> {
                ready.countDown();
                start.await();
                return passwordResetUseCase.resetPassword(token, FIRST_PASSWORD);
            });
            final Future<Boolean> second = pool.submit(() -> {
                ready.countDown();
                start.await();
                return passwordResetUseCase.resetPassword(token, SECOND_PASSWORD);
            });
            try {
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            } finally {
                start.countDown();
            }

            final boolean firstWon = first.get(30, TimeUnit.SECONDS);
            final boolean secondWon = second.get(30, TimeUnit.SECONDS);

            assertThat(firstWon).isNotEqualTo(secondWon);
            final String winner = firstWon ? FIRST_PASSWORD : SECOND_PASSWORD;
            assertThat(passwordEncoder.matches(winner, storedHash(email))).isTrue();
        }
    }

    @Test
    @DisplayName("A request right after a token was stored is throttled, whatever the token expiry")
    void requestRightAfterIssueIsThrottled() {
        final String email = newEmail();
        createUserWithToken(email);

        passwordResetUseCase.requestPasswordReset(email);

        assertThat(tokenCount(email)).isEqualTo(1);
    }

    @Test
    @DisplayName("A request after the cooldown issues a new token, whatever the token expiry")
    void requestAfterCooldownIssuesNewToken() {
        final String email = newEmail();
        createUserWithToken(email);
        jdbcTemplate.update(
                "UPDATE password_reset_tokens SET created_at = ?, expires_at = ? WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                LocalDateTime.now(ZoneId.systemDefault()).minusMinutes(30),
                LocalDateTime.now(ZoneId.systemDefault()).plusHours(24),
                email);

        passwordResetUseCase.requestPasswordReset(email);

        assertThat(tokenCount(email)).isEqualTo(2);
    }

    @Test
    @DisplayName("The issue time is stored with the token and read back")
    void issueTimeIsStored() {
        final String email = newEmail();
        final String token = createUserWithToken(email);

        final PasswordResetToken stored = tokenRepository
                .findByToken(PasswordResetService.hashToken(token))
                .orElseThrow();

        assertThat(stored.getCreatedAt())
                .isBetween(
                        LocalDateTime.now(ZoneId.systemDefault()).minusMinutes(1),
                        LocalDateTime.now(ZoneId.systemDefault()).plusMinutes(1));
    }

    @Test
    @DisplayName("Of two unused tokens the one issued last is found, whatever the token expiry")
    void lastIssuedUnusedTokenIsFound() {
        final String email = newEmail();
        final String older = createUserWithToken(email);
        final Long userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
        jdbcTemplate.update(
                "UPDATE password_reset_tokens SET created_at = ?, expires_at = ? WHERE user_id = ?",
                LocalDateTime.now(ZoneId.systemDefault()).minusMinutes(30),
                LocalDateTime.now(ZoneId.systemDefault()).plusHours(48),
                userId);
        final String newer = UUID.randomUUID().toString();
        tokenRepository.save(new PasswordResetToken(
                PasswordResetService.hashToken(newer),
                userId,
                LocalDateTime.now(ZoneId.systemDefault()).plusHours(24)));

        final PasswordResetToken found =
                tokenRepository.findByUserIdAndNotUsed(userId).orElseThrow();

        assertThat(found.getToken()).isEqualTo(PasswordResetService.hashToken(newer));
        assertThat(found.getToken()).isNotEqualTo(PasswordResetService.hashToken(older));
    }

    private int tokenCount(final String email) {
        return jdbcTemplate.queryForObject(
                "SELECT count(*) FROM password_reset_tokens WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                Integer.class,
                email);
    }

    private static String newEmail() {
        return "reset-" + UUID.randomUUID() + "@example.com";
    }

    private String createUserWithToken(final String email) {
        registrationUseCase.register(email, "Reset user", OLD_PASSWORD);
        final Long userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
        final String token = UUID.randomUUID().toString();
        tokenRepository.save(new PasswordResetToken(
                PasswordResetService.hashToken(token),
                userId,
                LocalDateTime.now(ZoneId.systemDefault()).plusHours(1)));
        return token;
    }

    private String storedHash(final String email) {
        return jdbcTemplate.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, email);
    }
}
