package org.apolenkov.application.service.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.stream.Stream;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;

@DisplayName("Registration service")
class JdbcRegistrationServiceTest {

    private static final String EMAIL = "user@example.com";
    private static final String PASSWORD = "secret123";

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder encoder = mock(PasswordEncoder.class);
    private final JdbcRegistrationService service = new JdbcRegistrationService(users, encoder);

    @ParameterizedTest
    @MethodSource("acceptedNames")
    @DisplayName("The account keeps the given name without the spaces around it")
    void keepsName(final String name) {
        when(users.findByEmail(EMAIL)).thenReturn(Optional.empty());
        when(encoder.encode(PASSWORD)).thenReturn("hash");
        when(users.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

        service.register(EMAIL, " " + name + " ", PASSWORD);

        final ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).save(saved.capture());
        assertThat(saved.getValue().getName()).isEqualTo(name);
        assertThat(saved.getValue().getEmail()).isEqualTo(EMAIL);
    }

    @ParameterizedTest
    @NullSource
    @MethodSource("refusedNames")
    @DisplayName("A missing, too short or too long name is refused before any account is looked up")
    void refusesName(final String name) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> service.register(EMAIL, name, PASSWORD))
                .withMessage("Name must be 2 to 120 characters long");

        verifyNoInteractions(users, encoder);
    }

    static Stream<String> acceptedNames() {
        return Stream.of("Al", "Ann Lee", "A".repeat(120));
    }

    static Stream<String> refusedNames() {
        return Stream.of("", "   ", " A ", "A".repeat(121));
    }
}
