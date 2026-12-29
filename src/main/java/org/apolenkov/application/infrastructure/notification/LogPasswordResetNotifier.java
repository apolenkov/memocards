package org.apolenkov.application.infrastructure.notification;

import org.apolenkov.application.config.constants.RouteConstants;
import org.apolenkov.application.config.logging.LogText;
import org.apolenkov.application.domain.port.PasswordResetNotifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Development adapter that writes the reset link to the application log.
 *
 * <p>The project has no mail integration. In the {@code dev} profile and in the local demo ({@code demo})
 * the link is read from the log instead of a mailbox. The adapter is not active in any other profile.</p>
 */
@Component
@Profile({"dev", "demo"})
public class LogPasswordResetNotifier implements PasswordResetNotifier {

    private static final Logger LOGGER = LoggerFactory.getLogger(LogPasswordResetNotifier.class);

    /**
     * Writes the reset link to the log.
     *
     * @param email email address of the account
     * @param token one-time reset token in plain form
     */
    @Override
    public void sendResetLink(final String email, final String token) {
        final String loggedEmail = LogText.clean(email);
        // codeql[java/sensitive-log] Dev/demo only: the local reset link replaces email delivery.
        LOGGER.warn(
                "LOCAL ONLY: password reset link for {}: /{}/{}",
                loggedEmail,
                RouteConstants.RESET_PASSWORD_ROUTE,
                token);
    }
}
