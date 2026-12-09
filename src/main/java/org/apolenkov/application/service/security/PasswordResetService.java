package org.apolenkov.application.service.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;
import org.apolenkov.application.domain.constants.BusinessConstants;
import org.apolenkov.application.domain.port.PasswordResetNotifier;
import org.apolenkov.application.domain.port.PasswordResetTokenRepository;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.domain.usecase.PasswordResetUseCase;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.PasswordResetToken;
import org.apolenkov.application.model.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Service implementation for password reset use cases.
 *
 * <p>The plain token leaves the service only through {@link PasswordResetNotifier}. The database
 * keeps a SHA-256 hash of the token, so a leaked table row cannot be used as a reset link.</p>
 */
@Service
public class PasswordResetService implements PasswordResetUseCase {

    private static final Logger LOGGER = LoggerFactory.getLogger(PasswordResetService.class);
    private static final Logger AUDIT_LOGGER = LoggerFactory.getLogger("org.apolenkov.application.audit");

    private final PasswordResetTokenRepository tokenRepository;
    private final UserRepository userRepository;
    private final UserUseCase userUseCase;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetNotifier notifier;

    /**
     * Creates PasswordResetService with required dependencies.
     *
     * @param tokenRepositoryValue repository for password reset token operations
     * @param userRepositoryValue repository for user operations
     * @param userUseCaseValue use case for user operations
     * @param passwordEncoderValue encoder for password hashing
     * @param notifierValue port that delivers the reset link to the account owner
     * @throws IllegalArgumentException if any parameter is null
     */
    public PasswordResetService(
            final PasswordResetTokenRepository tokenRepositoryValue,
            final UserRepository userRepositoryValue,
            final UserUseCase userUseCaseValue,
            final PasswordEncoder passwordEncoderValue,
            final PasswordResetNotifier notifierValue) {
        if (tokenRepositoryValue == null) {
            throw new IllegalArgumentException("PasswordResetTokenRepository cannot be null");
        }
        if (userRepositoryValue == null) {
            throw new IllegalArgumentException("UserRepository cannot be null");
        }
        if (userUseCaseValue == null) {
            throw new IllegalArgumentException("UserUseCase cannot be null");
        }
        if (passwordEncoderValue == null) {
            throw new IllegalArgumentException("PasswordEncoder cannot be null");
        }
        if (notifierValue == null) {
            throw new IllegalArgumentException("PasswordResetNotifier cannot be null");
        }

        this.tokenRepository = tokenRepositoryValue;
        this.userRepository = userRepositoryValue;
        this.userUseCase = userUseCaseValue;
        this.passwordEncoder = passwordEncoderValue;
        this.notifier = notifierValue;
    }

    /**
     * Starts a password reset for the account with the given email address.
     * Unknown addresses are ignored silently to prevent account enumeration. A second request
     * within {@link BusinessConstants#PASSWORD_RESET_COOLDOWN_MINUTES} minutes is ignored too,
     * so the form cannot flood a mailbox; the caller sees the same answer in every case.
     *
     * @param email email address entered in the request form
     * @throws IllegalArgumentException if email is null or empty
     */
    @Override
    @Transactional
    public void requestPasswordReset(final String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email cannot be null or empty");
        }

        final Optional<User> userOpt = userRepository.findByEmail(email.trim());
        if (userOpt.isEmpty()) {
            AUDIT_LOGGER.warn("Password reset requested for an unknown email address");
            return;
        }

        final User user = userOpt.get();
        final LocalDateTime now = LocalDateTime.now(ZoneId.systemDefault());
        final Optional<PasswordResetToken> previous = tokenRepository.findByUserIdAndNotUsed(user.getId());
        if (previous.isPresent() && wasIssuedRecently(previous.get(), now)) {
            AUDIT_LOGGER.warn("Password reset throttled: userId={}", user.getId());
            return;
        }

        // Invalidate any existing unused tokens for this user
        previous.ifPresent(token -> {
            tokenRepository.markAsUsed(token.getId());
            LOGGER.debug("Invalidated existing password reset token for userId={}", user.getId());
        });

        // UUID.randomUUID() draws 122 random bits from SecureRandom
        final String token = UUID.randomUUID().toString();
        final LocalDateTime expiresAt = now.plusHours(BusinessConstants.TOKEN_EXPIRATION_HOURS);

        tokenRepository.save(new PasswordResetToken(hashToken(token), user.getId(), expiresAt));
        sendLinkAfterCommit(user.getEmail(), token);

        AUDIT_LOGGER.info("Password reset token created: userId={}, expiresAt={}", user.getId(), expiresAt);
    }

    /**
     * Resets user's password using valid reset token.
     * Implements second step of password reset process.
     *
     * @param token password reset token to use
     * @param newPassword new password to set for user
     * @return true if password was successfully reset, false if token is unknown, used or expired
     *     (also when another request used the same token first)
     * @throws IllegalArgumentException if token or newPassword is null or empty
     * @throws RuntimeException if database operation fails
     */
    @Override
    @Transactional
    public boolean resetPassword(final String token, final String newPassword) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Token cannot be null or empty");
        }
        if (newPassword == null || newPassword.isBlank()) {
            throw new IllegalArgumentException("New password cannot be null or empty");
        }

        LOGGER.debug("Processing password reset with token");

        final Optional<PasswordResetToken> tokenOpt = tokenRepository.findByToken(hashToken(token.trim()));
        if (tokenOpt.isEmpty()) {
            AUDIT_LOGGER.warn("Password reset attempt with invalid token");
            return false;
        }

        final PasswordResetToken resetToken = tokenOpt.get();

        // Validate token is still valid
        if (resetToken.isUsed() || resetToken.isExpired()) {
            AUDIT_LOGGER.warn(
                    "Password reset attempt with {} token for userId={}",
                    resetToken.isUsed() ? "used" : "expired",
                    resetToken.getUserId());
            LOGGER.warn("Password reset failed - token is {}", resetToken.isUsed() ? "used" : "expired");
            return false;
        }

        // Use the token before the password changes: of two requests with the same token only one passes
        if (!tokenRepository.consume(resetToken.getId(), LocalDateTime.now(ZoneId.systemDefault()))) {
            AUDIT_LOGGER.warn(
                    "Password reset attempt with a token used or expired meanwhile: userId={}", resetToken.getUserId());
            return false;
        }

        // Retrieve associated user
        final Optional<User> userOpt = userRepository.findById(resetToken.getUserId());
        if (userOpt.isEmpty()) {
            LOGGER.error("Password reset token references non-existent user: userId={}", resetToken.getUserId());
            return false;
        }

        final User user = userOpt.get();

        // Hash the password exactly as typed: registration and sign-in do not trim it either
        user.setPasswordHash(passwordEncoder.encode(newPassword));

        // Use UserUseCase to ensure proper cache invalidation (both Caffeine and RequestScoped)
        userUseCase.updateUser(user);

        AUDIT_LOGGER.info("Password reset successful: userId={}", user.getId());

        return true;
    }

    /**
     * Validates whether password reset token is still valid for use.
     *
     * @param token password reset token to validate
     * @return true if token is valid and can be used
     * @throws IllegalArgumentException if token is null or empty
     */
    @Override
    public boolean isTokenValid(final String token) {
        if (token == null || token.isBlank()) {
            throw new IllegalArgumentException("Token cannot be null or empty");
        }

        LOGGER.debug("Validating password reset token");

        final Optional<PasswordResetToken> tokenOpt = tokenRepository.findByToken(hashToken(token.trim()));
        if (tokenOpt.isEmpty()) {
            LOGGER.debug("Token validation failed - token not found");
            return false;
        }

        final PasswordResetToken resetToken = tokenOpt.get();
        final boolean isValid = !resetToken.isUsed() && !resetToken.isExpired();

        if (!isValid) {
            LOGGER.debug("Token validation failed - used={}, expired={}", resetToken.isUsed(), resetToken.isExpired());
        }

        return isValid;
    }

    /**
     * Sends the reset link after the surrounding transaction commits. A link sent from inside the
     * transaction can reach the owner for a token that a later rollback never stored, and a slow mail
     * server would keep the database connection of the transaction busy. Without a transaction the link
     * is sent directly.
     *
     * @param email address of the account owner
     * @param token plain reset token
     */
    private void sendLinkAfterCommit(final String email, final String token) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            notifier.sendResetLink(email, token);
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                notifier.sendResetLink(email, token);
            }
        });
    }

    /**
     * Tells whether a token was issued less than the cooldown ago, by the issue time stored with the token.
     *
     * @param token the latest unused token of the user
     * @param now the current time
     * @return true if the token is younger than the cooldown
     */
    private static boolean wasIssuedRecently(final PasswordResetToken token, final LocalDateTime now) {
        return token.getCreatedAt().isAfter(now.minusMinutes(BusinessConstants.PASSWORD_RESET_COOLDOWN_MINUTES));
    }

    /**
     * Returns the SHA-256 hash of a reset token as lowercase hex.
     *
     * @param token token in plain form
     * @return hash that is stored in the database
     */
    static String hashToken(final String token) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
