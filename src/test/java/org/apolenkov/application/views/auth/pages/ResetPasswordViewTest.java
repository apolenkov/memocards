package org.apolenkov.application.views.auth.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.apolenkov.application.domain.usecase.PasswordResetUseCase;
import org.apolenkov.application.views.core.exception.EntityNotFoundException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks that an invalid reset link does not carry the token into the not-found error,
 * whose id and message are logged and shown.
 */
@DisplayName("ResetPasswordView invalid token")
class ResetPasswordViewTest {

    private static final String TOKEN = "4f6a2c8e-1d3b-4a5c-9e7f-0b1c2d3e4f5a";

    @Test
    @DisplayName("An invalid token is replaced by a fixed label in the error")
    void invalidTokenDoesNotReachTheError() {
        final PasswordResetUseCase useCase = mock(PasswordResetUseCase.class);
        when(useCase.isTokenValid(TOKEN)).thenReturn(false);
        final ResetPasswordView view = new ResetPasswordView(useCase);

        final EntityNotFoundException error =
                catchThrowableOfType(EntityNotFoundException.class, () -> view.setParameter(null, TOKEN));

        assertThat(error).isNotNull();
        assertThat(error.getEntityId()).isEqualTo(ResetPasswordView.TOKEN_ENTITY_ID);
        assertThat(error.getMessage()).doesNotContain(TOKEN);
        assertThat(error.getBackRoute()).doesNotContain(TOKEN);
    }
}
