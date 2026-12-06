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
import org.apolenkov.application.model.PasswordResetToken;
import org.apolenkov.application.service.user.RegistrationService;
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
    private static final String SECOND_PASSWORD = "Second-passw0rd";

    @Autowired
    private PasswordResetUseCase passwordResetUseCase;

    @Autowired
    private PasswordResetTokenRepository tokenRepository;

    @Autowired
    private RegistrationService registrationService;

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

    private static String newEmail() {
        return "reset-" + UUID.randomUUID() + "@example.com";
    }

    private String createUserWithToken(final String email) {
        registrationService.register(email, "Reset user", OLD_PASSWORD);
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
