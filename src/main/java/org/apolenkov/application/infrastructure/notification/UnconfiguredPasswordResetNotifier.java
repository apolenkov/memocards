package org.apolenkov.application.infrastructure.notification;

import org.apolenkov.application.domain.port.PasswordResetNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Adapter for profiles without a delivery channel.
 *
 * <p>No mail integration exists yet, so outside the {@code dev} and {@code demo} profiles the link is not delivered.
 * The adapter records that fact without the email address or the token.</p>
 */
@Component
@Profile("!dev & !demo")
public class UnconfiguredPasswordResetNotifier implements PasswordResetNotifier {

    private static final Logger LOGGER = LoggerFactory.getLogger(UnconfiguredPasswordResetNotifier.class);

    /**
     * Records that a reset link could not be delivered.
     *
     * @param email email address of the account (not logged)
     * @param token one-time reset token (not logged)
     */
    @Override
    public void sendResetLink(final String email, final String token) {
        LOGGER.warn("Password reset requested, but no delivery channel is configured; the link was not sent");
    }
}
