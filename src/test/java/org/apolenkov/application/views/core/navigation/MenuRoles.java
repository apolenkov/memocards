package org.apolenkov.application.views.core.navigation;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.apolenkov.application.config.security.SecurityConstants;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.User;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Signs a reader in for the menu tests and gives the menus the real role checks. */
final class MenuRoles {

    static final String[] USER = {SecurityConstants.ROLE_USER};
    static final String[] ADMIN = {SecurityConstants.ROLE_ADMIN};

    private MenuRoles() {
        throw new UnsupportedOperationException("Utility class");
    }

    static TopMenuAuthService authService() {
        final UserUseCase users = mock(UserUseCase.class);
        when(users.getCurrentUser()).thenReturn(new User(7L, "ann@example.com", "Ann"));
        return new TopMenuAuthService(users);
    }

    static void signIn(final String... roles) {
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("ann@example.com", "", roles));
    }

    static void signOut() {
        SecurityContextHolder.clearContext();
    }
}
