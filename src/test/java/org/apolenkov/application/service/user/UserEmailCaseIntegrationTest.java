package org.apolenkov.application.service.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;
import java.util.UUID;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.domain.port.PasswordResetTokenRepository;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.domain.usecase.PasswordResetUseCase;
import org.apolenkov.application.domain.usecase.RegistrationUseCase;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * Checks on PostgreSQL that one email address is one account, whatever the letter case of its spelling.
 */
@DisplayName("Email letter case integration tests")
class UserEmailCaseIntegrationTest extends BaseIntegrationTest {

    private static final String PASSWORD = "Passw0rd-case";

    @Autowired
    private RegistrationUseCase registrationUseCase;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private UserDetailsService userDetailsService;

    @Autowired
    private PasswordResetUseCase passwordResetUseCase;

    @Autowired
    private PasswordResetTokenRepository tokenRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @DisplayName("A registered address is stored in lower case")
    void registeredAddressIsStoredInLowerCase() {
        final String local = "stored-" + UUID.randomUUID();

        registrationUseCase.register(local + "@Example.COM", "Case user", PASSWORD);

        final String stored = jdbcTemplate.queryForObject(
                "SELECT email FROM users WHERE lower(email) = ?", String.class, local + "@example.com");
        assertThat(stored).isEqualTo(local + "@example.com");
    }

    @Test
    @DisplayName("The user is found by any spelling of the address")
    void userIsFoundByAnySpelling() {
        final String local = "found-" + UUID.randomUUID();
        registrationUseCase.register(local + "@example.com", "Case user", PASSWORD);
        final long userId =
                userRepository.findByEmail(local + "@example.com").orElseThrow().getId();

        assertThat(userRepository.findByEmail(local + "@EXAMPLE.COM"))
                .map(User::getId)
                .contains(userId);
        assertThat(userRepository.findByEmail(local.toUpperCase(Locale.ROOT) + "@Example.com"))
                .map(User::getId)
                .contains(userId);
    }

    @Test
    @DisplayName("A second registration in another letter case is refused")
    void secondRegistrationInOtherCaseIsRefused() {
        final String local = "twice-" + UUID.randomUUID();
        registrationUseCase.register(local + "@example.com", "First", PASSWORD);

        assertThatThrownBy(() -> registrationUseCase.register(local + "@EXAMPLE.com", "Second", PASSWORD))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("User already exists");

        final Integer rows = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM users WHERE lower(email) = ?", Integer.class, local + "@example.com");
        assertThat(rows).isEqualTo(1);
    }

    @Test
    @DisplayName("The database itself refuses two spellings of one address")
    void databaseRefusesTwoSpellingsOfOneAddress() {
        final String local = "index-" + UUID.randomUUID();
        jdbcTemplate.update("INSERT INTO users (email, name) VALUES (?, ?)", local + "@example.com", "First");

        assertThatThrownBy(() -> jdbcTemplate.update(
                        "INSERT INTO users (email, name) VALUES (?, ?)", local + "@Example.com", "Second"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("Login works with any spelling and the account keeps its lower case name")
    void loginWorksWithAnySpelling() {
        final String local = "login-" + UUID.randomUUID();
        registrationUseCase.register(local + "@example.com", "Case user", PASSWORD);

        final UserDetails details = userDetailsService.loadUserByUsername(local + "@EXAMPLE.COM");

        assertThat(details.getUsername()).isEqualTo(local + "@example.com");
        assertThat(passwordEncoder.matches(PASSWORD, details.getPassword())).isTrue();
    }

    @Test
    @DisplayName("A password reset request finds the account in any spelling of the address")
    void resetRequestFindsAccountInAnySpelling() {
        final String local = "reset-" + UUID.randomUUID();
        registrationUseCase.register(local + "@example.com", "Case user", PASSWORD);
        final long userId =
                userRepository.findByEmail(local + "@example.com").orElseThrow().getId();

        passwordResetUseCase.requestPasswordReset(local + "@Example.COM");

        assertThat(tokenRepository.findByUserIdAndNotUsed(userId)).isPresent();
    }
}
