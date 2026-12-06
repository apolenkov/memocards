package org.apolenkov.application.service.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@DisplayName("AdminAccessGuard Tests")
class AdminAccessGuardTest {

    private final AdminAccessGuard guard = new AdminAccessGuard();

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Should let an administrator through")
    void shouldAllowAdmin() {
        signIn("ROLE_ADMIN");

        assertThatCode(guard::requireAdmin).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("Should refuse a user without the ADMIN role")
    void shouldRefuseOrdinaryUser() {
        signIn("ROLE_USER");

        assertThatThrownBy(guard::requireAdmin).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    @DisplayName("Should refuse a caller who is not authenticated")
    void shouldRefuseAnonymousCaller() {
        assertThatThrownBy(guard::requireAdmin).isInstanceOf(AccessDeniedException.class);
    }

    private static void signIn(final String role) {
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(
                        "someone@example.com", null, List.of(new SimpleGrantedAuthority(role))));
    }
}
