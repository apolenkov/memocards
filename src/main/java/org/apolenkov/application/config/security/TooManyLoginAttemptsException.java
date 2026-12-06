package org.apolenkov.application.config.security;

import org.springframework.security.authentication.LockedException;

/**
 * Refuses a sign-in because the client address has used up its failed sign-ins in the current window.
 * It is a {@link LockedException}, so form login and the login page treat it as a failed sign-in.
 */
public final class TooManyLoginAttemptsException extends LockedException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with a fixed message that does not tell which account was tried.
     */
    public TooManyLoginAttemptsException() {
        super("Too many failed sign-ins from this address");
    }
}
