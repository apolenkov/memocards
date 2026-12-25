package org.apolenkov.application.infrastructure.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.apolenkov.application.domain.port.PasswordResetNotifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@DisplayName("Password reset notifier by profile")
class PasswordResetNotifierProfilesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(LogPasswordResetNotifier.class, UnconfiguredPasswordResetNotifier.class);

    @ParameterizedTest(name = "profiles {0} -> {1}")
    @CsvSource(
            delimiter = ';',
            value = {
                "dev; LogPasswordResetNotifier",
                "prod,demo; LogPasswordResetNotifier",
                "prod; UnconfiguredPasswordResetNotifier",
                "test; UnconfiguredPasswordResetNotifier"
            })
    @DisplayName("Only dev and the local demo write reset links to the log")
    void shouldPickNotifierByProfile(final String profiles, final String expected) {
        runner.withPropertyValues("spring.profiles.active=" + profiles).run(context -> {
            assertThat(context).hasSingleBean(PasswordResetNotifier.class);
            assertThat(context.getBean(PasswordResetNotifier.class).getClass().getSimpleName())
                    .isEqualTo(expected);
        });
    }

    @Test
    @DisplayName("No active profile picks the unconfigured notifier")
    void shouldPickUnconfiguredNotifierWithoutActiveProfile() {
        runner.run(context -> {
            assertThat(context).hasSingleBean(PasswordResetNotifier.class);
            assertThat(context.getBean(PasswordResetNotifier.class).getClass().getSimpleName())
                    .isEqualTo("UnconfiguredPasswordResetNotifier");
        });
    }
}
