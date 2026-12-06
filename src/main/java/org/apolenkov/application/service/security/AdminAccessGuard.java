package org.apolenkov.application.service.security;

import org.apolenkov.application.config.security.SecurityConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Lets only an administrator run an administrative use case.
 *
 * <p>The admin views carry {@code @RolesAllowed}, but the use case is the layer other callers reach
 * too, so it asks this guard before it changes anything.</p>
 */
@Component
public class AdminAccessGuard {

    private static final Logger AUDIT_LOGGER = LoggerFactory.getLogger("org.apolenkov.application.audit");

    /**
     * Checks that the current caller is authenticated and has the ADMIN role.
     *
     * @throws AccessDeniedException if nobody is authenticated or the caller is not an administrator
     */
    public void requireAdmin() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        final boolean admin = authentication != null
                && authentication.isAuthenticated()
                && authentication.getAuthorities().stream()
                        .anyMatch(authority -> SecurityConstants.ROLE_ADMIN.equals(authority.getAuthority()));
        if (!admin) {
            AUDIT_LOGGER.warn("Access denied: administrative action without the ADMIN role");
            throw new AccessDeniedException("Access denied");
        }
    }
}
