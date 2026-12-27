package org.apolenkov.application.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;
import org.apolenkov.application.testsupport.NameSamples;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("User Domain Model Tests")
class UserTest {

    private static final LocalDateTime PAST = LocalDateTime.of(2000, 1, 1, 12, 0);

    private static User validUser() {
        return new User(1L, "test@example.com", "Test User");
    }

    @Test
    @DisplayName("Should start empty with creation time set to now and no roles")
    void shouldStartEmptyWithCreationTimeSetToNow() {
        final LocalDateTime before = LocalDateTime.now();
        final User user = new User();
        final LocalDateTime after = LocalDateTime.now();

        assertThat(user.getId()).isNull();
        assertThat(user.getEmail()).isNull();
        assertThat(user.getName()).isNull();
        assertThat(user.getPasswordHash()).isNull();
        assertThat(user.getRoles()).isEmpty();
        assertThat(user.getCreatedAt()).isBetween(before, after);
    }

    @Test
    @DisplayName("Should trim email and name but keep inner whitespace")
    void shouldTrimEmailAndName() {
        final User user = new User(3L, "  user@example.com\t", "\n Ann  Lee ");

        assertThat(user.getId()).isEqualTo(3L);
        assertThat(user.getEmail()).isEqualTo("user@example.com");
        assertThat(user.getName()).isEqualTo("Ann  Lee");

        user.setEmail("  other@example.com ");
        user.setName("  Bob ");
        assertThat(user.getEmail()).isEqualTo("other@example.com");
        assertThat(user.getName()).isEqualTo("Bob");
    }

    @ParameterizedTest(name = "email [{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t", "\n \t"})
    @DisplayName("Should reject missing email and keep the previous one")
    void shouldRejectMissingEmail(final String email) {
        final User user = validUser();

        assertThatThrownBy(() -> new User(1L, email, "Name"))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("email is required");
        assertThatThrownBy(() -> user.setEmail(email))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("email is required");
        assertThat(user.getEmail()).isEqualTo("test@example.com");
    }

    @ParameterizedTest(name = "name [{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t", "\n \t"})
    @DisplayName("Should reject missing name and keep the previous one")
    void shouldRejectMissingName(final String name) {
        final User user = validUser();

        assertThatThrownBy(() -> new User(1L, "user@example.com", name))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("name is required");
        assertThatThrownBy(() -> user.setName(name))
                .isExactlyInstanceOf(IllegalArgumentException.class)
                .hasMessage("name is required");
        assertThat(user.getName()).isEqualTo("Test User");
    }

    @Test
    @DisplayName("Should check email before name when creating user")
    void shouldCheckEmailBeforeName() {
        assertThatThrownBy(() -> new User(1L, null, null)).hasMessage("email is required");
        assertThatThrownBy(() -> new User(1L, "user@example.com", null)).hasMessage("name is required");
    }

    @Test
    @DisplayName("Should store password hash exactly as given and allow clearing it")
    void shouldStorePasswordHashUnchanged() {
        final User user = validUser();

        user.setPasswordHash(" $2a$10$hash ");
        assertThat(user.getPasswordHash()).isEqualTo(" $2a$10$hash ");

        user.setPasswordHash(null);
        assertThat(user.getPasswordHash()).isNull();
    }

    @Test
    @DisplayName("Should prefix added roles with ROLE_ unless already prefixed")
    void shouldPrefixAddedRoles() {
        final User user = validUser();

        user.addRole("USER");
        user.addRole("ROLE_ADMIN");

        assertThat(user.getRoles()).containsExactlyInAnyOrder("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    @DisplayName("Should keep a single role when the same role is added with and without prefix")
    void shouldCollapseDuplicateRoles() {
        final User user = validUser();

        user.addRole("USER");
        user.addRole("USER");
        user.addRole("ROLE_USER");

        assertThat(user.getRoles()).containsExactly("ROLE_USER");
    }

    @ParameterizedTest(name = "role [{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {" ", "   ", "\t"})
    @DisplayName("Should ignore null and blank roles")
    void shouldIgnoreBlankRole(final String role) {
        final User user = validUser();

        user.addRole(role);

        assertThat(user.getRoles()).isEmpty();
    }

    @Test
    @DisplayName("Should return read-only live view of roles")
    void shouldReturnReadOnlyLiveViewOfRoles() {
        final User user = validUser();
        final Set<String> view = user.getRoles();

        assertThatThrownBy(() -> view.add("ROLE_HACKER")).isExactlyInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(view::clear).isExactlyInstanceOf(UnsupportedOperationException.class);
        assertThat(user.getRoles()).isEmpty();

        user.addRole("USER");
        assertThat(view).containsExactly("ROLE_USER");
    }

    @Test
    @DisplayName("Should replace roles with a copy of the given set and keep them as given")
    void shouldReplaceRolesWithCopy() {
        final User user = validUser();
        user.addRole("OLD");
        final Set<String> source = new HashSet<>(Set.of("USER", "ROLE_ADMIN"));

        user.setRoles(source);
        source.add("ROLE_LEAKED");

        assertThat(user.getRoles()).containsExactlyInAnyOrder("USER", "ROLE_ADMIN");
    }

    @Test
    @DisplayName("Should allow adding roles after setting an immutable set")
    void shouldAllowAddingRolesAfterSettingImmutableSet() {
        final User user = validUser();
        user.setRoles(Set.of("ROLE_USER"));

        user.addRole("ADMIN");

        assertThat(user.getRoles()).containsExactlyInAnyOrder("ROLE_USER", "ROLE_ADMIN");
    }

    @Test
    @DisplayName("Should treat null roles as empty")
    void shouldTreatNullRolesAsEmpty() {
        final User user = validUser();
        user.addRole("USER");

        user.setRoles(null);

        assertThat(user.getRoles()).isEmpty();
        user.addRole("ADMIN");
        assertThat(user.getRoles()).containsExactly("ROLE_ADMIN");
    }

    @Test
    @DisplayName("Should compare users by id only")
    void shouldCompareById() {
        final User user = new User(1L, "a@example.com", "A");
        final User sameId = new User(1L, "b@example.com", "B");
        final User otherId = new User(2L, "a@example.com", "A");

        final User sameInstance = user;
        final Object stranger = "1";
        final Object nothing = null;

        assertThat(user).isEqualTo(sameInstance).isEqualTo(sameId).hasSameHashCodeAs(sameId);
        assertThat(sameId).isEqualTo(user);
        assertThat(user).isNotEqualTo(otherId).isNotEqualTo(stranger).isNotEqualTo(nothing);
        assertThat(user.hashCode()).isNotEqualTo(otherId.hashCode());

        sameId.setId(3L);
        assertThat(user).isNotEqualTo(sameId);
    }

    @Test
    @DisplayName("Should print id, email, name and creation time but never password hash or roles")
    void shouldPrintWithoutSecrets() {
        final User user = validUser();
        user.setPasswordHash("secret-hash");
        user.addRole("ADMIN");
        user.setCreatedAt(PAST);

        assertThat(user)
                .hasToString("User{id=1, email='test@example.com', name='Test User', createdAt=2000-01-01T12:00}");
    }

    @Test
    @DisplayName("Should pass bean validation when required fields are present")
    void shouldPassBeanValidationForValidUser() {
        assertThat(violationsOf(validUser())).isEmpty();
    }

    @Test
    @DisplayName("Should fail bean validation for user created without email and name")
    void shouldFailBeanValidationForEmptyUser() {
        assertThat(violationsOf(new User()))
                .extracting(v -> v.getPropertyPath().toString())
                .containsExactlyInAnyOrder("email", "name");
    }

    @Test
    @DisplayName("Should fail bean validation for malformed email even though the setter accepts it")
    void shouldLeaveEmailFormatToBeanValidation() {
        final User user = validUser();

        user.setEmail("not-an-email");

        assertThat(user.getEmail()).isEqualTo("not-an-email");
        assertThat(violationsOf(user))
                .singleElement()
                .satisfies(v -> assertThat(v.getPropertyPath()).hasToString("email"));
    }

    @Test
    @DisplayName("Should limit name to 120 and password hash to 255 characters in bean validation")
    void shouldLimitNameAndPasswordHashInBeanValidation() {
        final User atLimit = validUser();
        atLimit.setName("A".repeat(120));
        atLimit.setPasswordHash("h".repeat(255));
        assertThat(violationsOf(atLimit)).isEmpty();

        final User overLimit = validUser();
        overLimit.setName("A".repeat(121));
        overLimit.setPasswordHash("h".repeat(256));
        assertThat(violationsOf(overLimit))
                .extracting(ConstraintViolation::getPropertyPath)
                .extracting(Object::toString)
                .containsExactlyInAnyOrder("name", "passwordHash");
    }

    @Test
    @DisplayName("Should count the name in characters, not in Java chars, as the database column does")
    void shouldCountNameInCodePoints() {
        final User atLimit = validUser();
        atLimit.setName(NameSamples.RARE_LETTER.repeat(120));
        assertThat(violationsOf(atLimit)).isEmpty();

        final User overLimit = validUser();
        overLimit.setName(NameSamples.RARE_LETTER.repeat(121));
        assertThat(violationsOf(overLimit))
                .singleElement()
                .satisfies(v -> assertThat(v.getPropertyPath()).hasToString("name"));
    }

    // The factory is closed after the call; only the violations, which are plain objects, are used afterwards
    private static <T> Set<ConstraintViolation<T>> violationsOf(final T bean) {
        try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
            return factory.getValidator().validate(bean);
        }
    }
}
