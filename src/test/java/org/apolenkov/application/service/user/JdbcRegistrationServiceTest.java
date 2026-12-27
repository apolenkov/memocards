package org.apolenkov.application.service.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

@DisplayName("Registration service")
class JdbcRegistrationServiceTest {

    private static final String EMAIL = "user@example.com";
    private static final String PASSWORD = "secret123";

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final JdbcRegistrationService service = new JdbcRegistrationService(users, encoder);

    @ParameterizedTest(name = "sample {index}")
    @MethodSource("org.apolenkov.application.testsupport.NameSamples#accepted")
    @DisplayName("The account keeps the given name without the invisible characters around it")
    void keepsName(final String name, final String kept) {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(encoder.encode(PASSWORD)).thenReturn("hash");
        when(users.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.register(EMAIL, name, PASSWORD);

        final ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo(kept);
        assertThat(saved.getValue().getEmail()).isEqualTo(EMAIL);
    }

    @ParameterizedTest(name = "sample {index}")
    @MethodSource("org.apolenkov.application.testsupport.NameSamples#refused")
    @DisplayName("A name that the form refuses is refused before any account is looked up")
    void refusesName(final String name) {
        assertRefused(name);
    }

    @Test
    @DisplayName("A missing name is refused")
    void refusesNull() {
        assertRefused(null);
    }

    private void assertRefused(final String name) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.register(EMAIL, name, PASSWORD))
                .withMessageStartingWith("Name is refused: ");

        verifyNoInteractions(users, encoder);
    }
}
