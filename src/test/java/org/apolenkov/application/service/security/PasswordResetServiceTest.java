package org.apolenkov.application.service.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
import org.apolenkov.application.testsupport.AfterCommitHarness;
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
    private static final String PLAIN_TOKEN = "4f6a2c8e-1d3b-4a5c-9e7f-0b1c2d3e4f5a";
    private static final String NEW_PASSWORD = "New-passw0rd";
    private static final String ENCODED = "encoded-hash";
    private static final long TOKEN_ID = 5L;
    private static final long USER_ID = 7L;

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
        verify(notifier).sendResetLink(eq(EMAIL), sentToken.capture());
        final ArgumentCaptor<PasswordResetToken> stored = ArgumentCaptor.forClass(PasswordResetToken.class);
        verify(tokenRepository).save(stored.capture());

        assertThat(stored.getValue().getToken())
                .isNotEqualTo(sentToken.getValue())
                .isEqualTo(PasswordResetService.hashToken(sentToken.getValue()))
                .hasSize(64);
        assertThat(stored.getValue().getUserId()).isEqualTo(7L);
    }

    @Test
    @DisplayName("Should send the reset link only after the transaction commits")
    void shouldSendLinkOnlyAfterCommit() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(new User(USER_ID, EMAIL, "User")));
        when(tokenRepository.findByUserIdAndNotUsed(USER_ID)).thenReturn(Optional.empty());

        try (AfterCommitHarness harness = new AfterCommitHarness()) {
            harness.inTransaction(() -> {
                service.requestPasswordReset(EMAIL);
                verify(notifier, never()).sendResetLink(anyString(), anyString());
            });
        }

        verify(notifier).sendResetLink(eq(EMAIL), anyString());
    }

    @Test
    @DisplayName("Should not send a reset link when the transaction rolls back")
    void shouldNotSendLinkWhenTransactionRollsBack() {
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(new User(USER_ID, EMAIL, "User")));
        when(tokenRepository.findByUserIdAndNotUsed(USER_ID)).thenReturn(Optional.empty());

        try (AfterCommitHarness harness = new AfterCommitHarness()) {
            harness.inTransactionThatRollsBack(() -> service.requestPasswordReset(EMAIL));
        }

        verify(notifier, never()).sendResetLink(anyString(), anyString());
    }

    @Test
    @DisplayName("Should invalidate the previous unused token")
    void shouldInvalidatePreviousToken() {
        final PasswordResetToken previous =
                new PasswordResetToken("old", 7L, LocalDateTime.now().plusHours(1));
        previous.setCreatedAt(LocalDateTime.now().minusMinutes(BusinessConstants.PASSWORD_RESET_COOLDOWN_MINUTES + 5));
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
                "recent", 7L, LocalDateTime.now().plusHours(BusinessConstants.TOKEN_EXPIRATION_HOURS));
        recent.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        recent.setId(4L);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(new User(7L, EMAIL, "User")));
        when(tokenRepository.findByUserIdAndNotUsed(7L)).thenReturn(Optional.of(recent));

        service.requestPasswordReset(EMAIL);

        verify(tokenRepository, never()).markAsUsed(4L);
        verify(tokenRepository, never()).save(any());
        verify(notifier, never()).sendResetLink(anyString(), anyString());
    }

    @Test
    @DisplayName("Should decide the cooldown by the issue time and not by the expiry")
    void shouldIgnoreExpiryForCooldown() {
        final PasswordResetToken old = new PasswordResetToken(
                "old", 7L, LocalDateTime.now().plusHours(BusinessConstants.TOKEN_EXPIRATION_HOURS));
        old.setCreatedAt(LocalDateTime.now().minusMinutes(BusinessConstants.PASSWORD_RESET_COOLDOWN_MINUTES + 5));
        old.setId(5L);
        when(userRepository.findByEmail(EMAIL)).thenReturn(Optional.of(new User(7L, EMAIL, "User")));
        when(tokenRepository.findByUserIdAndNotUsed(7L)).thenReturn(Optional.of(old));

        service.requestPasswordReset(EMAIL);

        verify(tokenRepository).markAsUsed(5L);
        verify(tokenRepository).save(any());
        verify(notifier).sendResetLink(eq(EMAIL), anyString());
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

    @Test
    @DisplayName("Should reset the password with a valid token")
    void shouldResetPasswordWithValidToken() {
        final User user = new User(USER_ID, EMAIL, "User");
        storedToken(LocalDateTime.now().plusHours(1), false);
        when(tokenRepository.consume(eq(TOKEN_ID), any(LocalDateTime.class))).thenReturn(true);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode(NEW_PASSWORD)).thenReturn(ENCODED);

        assertThat(service.resetPassword(PLAIN_TOKEN, NEW_PASSWORD)).isTrue();

        assertThat(user.getPasswordHash()).isEqualTo(ENCODED);
        verify(userUseCase).updateUser(user);
    }

    @Test
    @DisplayName("Should refuse an unknown token")
    void shouldRefuseUnknownToken() {
        when(tokenRepository.findByToken(PasswordResetService.hashToken(PLAIN_TOKEN)))
                .thenReturn(Optional.empty());

        assertThat(service.resetPassword(PLAIN_TOKEN, NEW_PASSWORD)).isFalse();

        verify(tokenRepository, never()).consume(anyLong(), any());
        verifyNoInteractions(passwordEncoder, userUseCase);
    }

    @Test
    @DisplayName("Should refuse a used token")
    void shouldRefuseUsedToken() {
        storedToken(LocalDateTime.now().plusHours(1), true);

        assertThat(service.resetPassword(PLAIN_TOKEN, NEW_PASSWORD)).isFalse();

        verify(tokenRepository, never()).consume(anyLong(), any());
        verifyNoInteractions(passwordEncoder, userUseCase);
    }

    @Test
    @DisplayName("Should refuse an expired token")
    void shouldRefuseExpiredToken() {
        storedToken(LocalDateTime.now().minusMinutes(1), false);

        assertThat(service.resetPassword(PLAIN_TOKEN, NEW_PASSWORD)).isFalse();

        verify(tokenRepository, never()).consume(anyLong(), any());
        verifyNoInteractions(passwordEncoder, userUseCase);
    }

    @Test
    @DisplayName("Should reject a blank new password")
    void shouldRejectBlankPassword() {
        assertThatThrownBy(() -> service.resetPassword(PLAIN_TOKEN, "   "))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(tokenRepository, passwordEncoder, userUseCase);
    }

    @Test
    @DisplayName("Should keep the password when another request used the token first")
    void shouldKeepPasswordWhenTokenConsumedMeanwhile() {
        storedToken(LocalDateTime.now().plusHours(1), false);
        when(tokenRepository.consume(eq(TOKEN_ID), any(LocalDateTime.class))).thenReturn(false);

        assertThat(service.resetPassword(PLAIN_TOKEN, NEW_PASSWORD)).isFalse();

        verify(userRepository, never()).findById(anyLong());
        verifyNoInteractions(passwordEncoder, userUseCase);
    }

    @Test
    @DisplayName("Should encode the new password exactly as typed, spaces included")
    void shouldEncodePasswordWithoutTrimming() {
        final String withSpaces = "  New passw0rd  ";
        storedToken(LocalDateTime.now().plusHours(1), false);
        when(tokenRepository.consume(eq(TOKEN_ID), any(LocalDateTime.class))).thenReturn(true);
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(new User(USER_ID, EMAIL, "User")));

        service.resetPassword(PLAIN_TOKEN, withSpaces);

        final ArgumentCaptor<CharSequence> encoded = ArgumentCaptor.forClass(CharSequence.class);
        verify(passwordEncoder).encode(encoded.capture());
        assertThat(encoded.getValue()).hasToString(withSpaces);
    }

    private void storedToken(final LocalDateTime expiresAt, final boolean used) {
        final PasswordResetToken token =
                new PasswordResetToken(PasswordResetService.hashToken(PLAIN_TOKEN), USER_ID, expiresAt);
        token.setId(TOKEN_ID);
        token.setUsed(used);
        when(tokenRepository.findByToken(PasswordResetService.hashToken(PLAIN_TOKEN)))
                .thenReturn(Optional.of(token));
    }
}
