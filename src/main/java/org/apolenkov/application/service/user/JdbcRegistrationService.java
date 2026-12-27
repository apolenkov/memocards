package org.apolenkov.application.service.user;

import org.apolenkov.application.config.security.SecurityConstants;
import org.apolenkov.application.domain.constants.BusinessConstants;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.domain.usecase.RegistrationUseCase;
import org.apolenkov.application.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * JDBC-based implementation of user registration service with secure password hashing.
 */
@Service
@Profile({"dev", "prod", "test"})
public class JdbcRegistrationService implements RegistrationUseCase {

    private static final Logger LOGGER = LoggerFactory.getLogger(JdbcRegistrationService.class);
    private static final Logger AUDIT_LOGGER = LoggerFactory.getLogger("org.apolenkov.application.audit");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    /**
     * Creates a new JdbcRegistrationService with required dependencies.
     *
     * @param userRepositoryValue the repository for user persistence operations
     * @param passwordEncoderValue the encoder for secure password hashing
     */
    public JdbcRegistrationService(
            final UserRepository userRepositoryValue, final PasswordEncoder passwordEncoderValue) {
        this.userRepository = userRepositoryValue;
        this.passwordEncoder = passwordEncoderValue;
    }

    /**
     * Registers a new user account with secure password hashing and default USER role.
     * Validates the name and email uniqueness.
     *
     * @param email the email address for the new user account
     * @param name the display name for the new user
     * @param rawPassword the plain text password to be hashed and stored
     * @throws IllegalArgumentException if the name is too short or too long, or a user with the specified email
     *     already exists
     */
    @Override
    @Transactional
    public void register(final String email, final String name, final String rawPassword) {
        LOGGER.debug("Processing registration request");
        final String displayName = requireName(name);

        userRepository.findByEmail(email).ifPresent(u -> {
            AUDIT_LOGGER.warn("Registration attempt with an email that is already registered");
            throw new IllegalArgumentException("User already exists");
        });

        final User user = new User();
        user.setEmail(email);
        user.setName(displayName);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.addRole(SecurityConstants.ROLE_USER);

        final User savedUser = userRepository.save(user);

        AUDIT_LOGGER.info("New user registered: userId={}", savedUser.getId());
    }

    private static String requireName(final String name) {
        final String trimmed = name == null ? "" : name.trim();
        if (trimmed.length() < BusinessConstants.NAME_MIN_LENGTH
                || trimmed.length() > BusinessConstants.NAME_MAX_LENGTH) {
            throw new IllegalArgumentException("Name must be %d to %d characters long"
                    .formatted(BusinessConstants.NAME_MIN_LENGTH, BusinessConstants.NAME_MAX_LENGTH));
        }
        return trimmed;
    }
}
