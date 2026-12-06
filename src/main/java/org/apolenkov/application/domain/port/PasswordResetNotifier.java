package org.apolenkov.application.domain.port;

/**
 * Outbound port that delivers a password reset link to the owner of an account.
 *
 * <p>The reset token must reach only the mailbox owner. The browser that requested the reset
 * never receives the token, so the request form gives the same answer for known and unknown
 * email addresses. Adapters choose the delivery channel.</p>
 */
@FunctionalInterface
public interface PasswordResetNotifier {

    /**
     * Delivers a one-time reset link to the account owner.
     *
     * @param email email address of the account
     * @param token one-time reset token in plain form; only its hash is stored
     */
    void sendResetLink(String email, String token);
}
