package org.apolenkov.application.config.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.apolenkov.application.config.security.SecurityConstants;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
@DisplayName("DataInitializer demo users")
class DataInitializerTest {

    private static final SeedConfig.Test NO_TEST_DATA = new SeedConfig.Test(false, null, null, null);

    @Mock
    private UserRepository users;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Test
    @DisplayName("Creates no demo users when demo seeding is disabled")
    void shouldNotCreateDemoUsersWhenSeedingDisabled() throws Exception {
        final DataInitializer initializer =
                new DataInitializer(new SeedConfig(new SeedConfig.Demo(false, null, null), NO_TEST_DATA));

        initializer.ensureDomainUsers(users, passwordEncoder).run();

        verifyNoInteractions(users, passwordEncoder);
    }

    @Test
    @DisplayName("Creates both demo users with the configured passwords when seeding is enabled")
    void shouldCreateDemoUsersWhenSeedingEnabled() throws Exception {
        when(users.findByEmail(anyString())).thenReturn(Optional.empty());
        when(passwordEncoder.encode(anyString())).thenAnswer(call -> "hash:" + call.getArgument(0));
        final DataInitializer initializer = new DataInitializer(
                new SeedConfig(new SeedConfig.Demo(true, "admin-secret", "user-secret"), NO_TEST_DATA));

        initializer.ensureDomainUsers(users, passwordEncoder).run();

        final ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users, times(2)).save(saved.capture());
        final List<User> created = saved.getAllValues();
        assertThat(created).extracting(User::getEmail).containsExactly("user@example.com", "admin@example.com");
        assertThat(created.get(1).getPasswordHash()).isEqualTo("hash:admin-secret");
        assertThat(created.get(1).getRoles()).containsExactly(SecurityConstants.ROLE_ADMIN);
        verify(passwordEncoder, times(2)).encode(any());
    }
}
