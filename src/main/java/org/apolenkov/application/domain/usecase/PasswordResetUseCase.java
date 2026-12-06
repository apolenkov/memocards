package org.apolenkov.application.domain.usecase;

/**
 * Core business operations for password reset functionality.
 */
public interface PasswordResetUseCase {
    /**
     * Starts a password reset for the account with the given email address.
     *
     * <p>For a known account a one-time token is created and the reset link is sent to the account
     * owner. For an unknown address nothing happens. The caller gets no result either way, so the
     * request form cannot be used to find out which addresses have accounts.</p>
     *
     * @param email email address entered in the request form
     * @throws IllegalArgumentException if email is null or empty
     */
    void requestPasswordReset(String email);

    /**
     * Resets user's password using valid reset token.
     *
     * @param token password reset token to use
     * @param newPassword new password to set for user
     * @return true if password was successfully reset, false if token is invalid
     * @throws IllegalArgumentException if token or newPassword is null or empty
     */
    boolean resetPassword(String token, String newPassword);

    /**
     * Validates whether password reset token is still valid for use.
     *
     * @param token password reset token to validate
     * @return true if token is valid and can be used
     * @throws IllegalArgumentException if token is null or empty
     */
    boolean isTokenValid(String token);
}
