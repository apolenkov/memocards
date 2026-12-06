package org.apolenkov.application.config.security;

import java.util.Optional;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;

/**
 * Refuses sign-ins from a client address that has used up its failed sign-ins, before the password is checked.
 *
 * <p>Form login ({@code POST /login}) and the login page both go through the authentication manager,
 * so one check here limits both. A correct password does not help while the address is blocked.
 * The sign-ins being checked at the moment count against the limit too, so a burst of parallel requests
 * cannot all pass the check before the first failure is recorded.
 */
public final class RateLimitedAuthenticationProvider implements AuthenticationProvider {

    private final AuthenticationProvider delegate;
    private final FailedLoginMonitor monitor;

    /**
     * Wraps the provider that checks the credentials.
     *
     * @param delegateProvider provider that checks the user name and the password
     * @param failedLoginMonitor counter of failed sign-ins per client address
     */
    public RateLimitedAuthenticationProvider(
            final AuthenticationProvider delegateProvider, final FailedLoginMonitor failedLoginMonitor) {
        this.delegate = delegateProvider;
        this.monitor = failedLoginMonitor;
    }

    /**
     * Refuses the sign-in if the client of the current request is blocked, otherwise lets the delegate decide.
     *
     * @param authentication the sign-in request
     * @return the authenticated user, or null if the delegate does not handle this request
     * @throws AuthenticationException if the client is blocked or the delegate refuses the credentials
     */
    @Override
    public Authentication authenticate(final Authentication authentication) throws AuthenticationException {
        final Optional<String> address = monitor.currentClientAddress();
        if (address.isEmpty()) {
            return delegate.authenticate(authentication);
        }
        if (!monitor.tryStartAttempt(address.get())) {
            monitor.logRefusal(authentication.getName(), address.get());
            throw new TooManyLoginAttemptsException();
        }
        try {
            return delegate.authenticate(authentication);
        } finally {
            monitor.finishAttempt(address.get());
        }
    }

    /**
     * Supports the same requests as the delegate.
     *
     * @param authentication type of the sign-in request
     * @return true if the delegate supports it
     */
    @Override
    public boolean supports(final Class<?> authentication) {
        return delegate.supports(authentication);
    }
}
