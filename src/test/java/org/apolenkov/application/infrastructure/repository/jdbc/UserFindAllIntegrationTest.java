package org.apolenkov.application.infrastructure.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apolenkov.application.BaseIntegrationTest;
import org.apolenkov.application.domain.port.UserRepository;
import org.apolenkov.application.model.User;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@DisplayName("User findAll integration tests")
class UserFindAllIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private UserRepository userRepository;

    @MockitoSpyBean
    private JdbcTemplate jdbcTemplate;

    private User saveUser(final String prefix, final String... roles) {
        final User user = new User();
        user.setEmail(prefix + "-" + UUID.randomUUID() + "@example.com");
        user.setName(prefix);
        user.setPasswordHash("hashedPassword");
        for (final String role : roles) {
            user.addRole(role);
        }
        return userRepository.save(user);
    }

    /**
     * Counts the queries that the adapter hands to JdbcTemplate with a row mapper: one per statement it sends.
     *
     * @return the number of such queries since the last reset of the spy
     */
    private long queriesWithRowMapper() {
        return Mockito.mockingDetails(jdbcTemplate).getInvocations().stream()
                .filter(call -> call.getMethod().getName().equals("query"))
                .filter(call -> call.getRawArguments().length > 1 && call.getRawArguments()[1] instanceof RowMapper)
                .count();
    }

    @Test
    @DisplayName("Returns the roles of every user")
    void returnsRolesOfEveryUser() {
        final User plain = saveUser("plain", "USER");
        final User admin = saveUser("admin", "USER", "ADMIN");
        final User none = saveUser("none");

        final List<User> all = userRepository.findAll();

        assertThat(all).extracting(User::getEmail).contains(plain.getEmail(), admin.getEmail(), none.getEmail());
        assertThat(roleOf(all, plain)).containsExactlyInAnyOrder("ROLE_USER");
        assertThat(roleOf(all, admin)).containsExactlyInAnyOrder("ROLE_USER", "ROLE_ADMIN");
        assertThat(roleOf(all, none)).isEmpty();
    }

    @Test
    @DisplayName("Loads the roles with the users, not with one more query per user")
    void usesOneQueryWhateverTheNumberOfUsers() {
        for (int i = 0; i < 5; i++) {
            saveUser("many" + i, "USER");
        }
        Mockito.clearInvocations(jdbcTemplate);

        userRepository.findAll();

        assertThat(queriesWithRowMapper()).isEqualTo(1);
    }

    private static Set<String> roleOf(final List<User> users, final User wanted) {
        return users.stream()
                .filter(user -> user.getEmail().equals(wanted.getEmail()))
                .findFirst()
                .orElseThrow()
                .getRoles();
    }
}
