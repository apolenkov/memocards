package org.apolenkov.application.domain.port;

/**
 * Outbound port for password reset link delivery.
 *
 * <p>The requesting browser never receives the token, so the request form gives the same answer
 * for known and unknown email addresses. The current adapters provide a private local outbox
 * or report that delivery is unavailable; no mailbox delivery is configured.</p>
 */
@FunctionalInterface
public interface PasswordResetNotifier {

    /**
     * Passes a one-time reset token to the configured delivery adapter.
     *
     * @param token one-time reset token in plain form; only its hash is stored
     */
    void sendResetLink(String token);
}
