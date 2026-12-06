package org.apolenkov.application.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Optional;
import org.apolenkov.application.domain.constants.BusinessConstants;
import org.apolenkov.application.domain.port.PasswordResetNotifier;
import org.apolenkov.application.domain.port.PasswordResetTokenRepository;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.PasswordResetToken;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
@DisplayName("PasswordResetService Tests")
class PasswordResetServiceTest {

    private static final String EMAIL = "user@example.com";

    @Mock
    private PasswordResetTokenRepository tokenRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private UserUseCase userUseCase;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private PasswordResetNotifier notifier;

    private PasswordResetService service;

    @BeforeEach
    void setUp() {
        service = new PasswordResetService(tokenRepository, userRepository, userUseCase, passwordEncoder, notifier);
    }

    @Test
    @DisplayName("Should do nothing visible for an unknown email")
    void shouldIgnoreUnknownEmail() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        service.requestPasswordReset(EMAIL);

        verify(tokenRepository, never()).save(any());
        verify(notifier, never()).sendResetLink(anyString(), anyString());
    }

    @Test
    @DisplayName("Should send the plain token to the owner and store only its hash")
    void shouldSendPlainTokenAndStoreHash() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(new User(7L, EMAIL, "User")));
        when(tokenRepository.findByUserIdAndNotUsed(7L)).thenReturn(Optional.empty());

        service.requestPasswordReset(EMAIL);

        final ArgumentCaptor<String> sentToken = ArgumentCaptor.forClass(String.class);
        verify(notifier).sendResetLink(org.mockito.ArgumentMatchers.eq(EMAIL), sentToken.capture());
        final ArgumentCaptor<PasswordResetToken> stored = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(stored.capture());

        assertThat(stored.getValue().getToken())
                .isNotEqualTo(sentToken.getValue())
                .isEqualTo(PasswordResetService.hashToken(sentToken.getValue()))
                .hasSize(64);
        assertThat(stored.getValue().getUserId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("Should invalidate the previous unused token")
    void shouldInvalidatePreviousToken() {
        final PasswordResetToken previous =
                new PasswordResetToken("old", 7L, LocalDateTime.now().plusHours(1));
        previous.setId(3L);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(new User(7L, EMAIL, "User")));
        when(tokenRepository.findByUserIdAndNotUsed(7L)).thenReturn(Optional.of(previous));

        service.requestPasswordReset(EMAIL);

        verify(tokenRepository).markAsUsed(3L);
    }

    @Test
    @DisplayName("Should not send a second link within the cooldown")
    void shouldThrottleRepeatedRequest() {
        final PasswordResetToken recent = new PasswordResetToken(
                "recent",
                7L,
                LocalDateTime.now()
                        .plusHours(BusinessConstants.TOKEN_EXPIRATION_HOURS)
                        .minusMinutes(1));
        recent.setId(4L);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(new User(7L, EMAIL, "User")));
        when(tokenRepository.findByUserIdAndNotUsed(7L)).thenReturn(Optional.of(recent));

        service.requestPasswordReset(EMAIL);

        verify(tokenRepository, never()).markAsUsed(4L);
        verify(tokenRepository, never()).save(any());
        verify(notifier, never()).sendResetLink(anyString(), anyString());
    }

    @Test
    @DisplayName("Should look up the reset token by its hash")
    void shouldValidateTokenByHash() {
        final String plain = "4f6a2c8e-1d3b-4a5c-9e7f-0b1c2d3e4f5a";
        final PasswordResetToken stored = new PasswordResetToken(
                PasswordResetService.hashToken(plain), 7L, LocalDateTime.now().plusHours(1));
        when(tokenRepository.findByToken(PasswordResetService.hashToken(plain))).thenReturn(Optional.of(stored));

        assertThat(service.isTokenValid(plain)).isTrue();
    }

    @Test
    @DisplayName("Should reject the stored hash used as a link")
    void shouldRejectStoredHashAsToken() {
        final String hash = PasswordResetService.hashToken("4f6a2c8e-1d3b-4a5c-9e7f-0b1c2d3e4f5a");
        when(tokenRepository.findByToken(PasswordResetService.hashToken(hash))).thenReturn(Optional.empty());

        assertThat(service.isTokenValid(hash)).isFalse();
    }
}
