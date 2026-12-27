package org.apolenkov.application.config.vaadin;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.apolenkov.application.views.auth.constants.AuthConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Translation files")
class MessagesTest {

    private static final Path MESSAGES = Path.of("src/main/resources/i18n");
    private static final Path SOURCE_ROOT = Path.of("src/main/java");

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"en", "es", "ru"})
    @DisplayName("Should define each key once and the same keys as English")
    void shouldHaveSameUniqueKeys(final String language) throws IOException {
        assertThat(keys(language)).doesNotHaveDuplicates().containsExactlyInAnyOrderElementsOf(keys("en"));
    }

    @Test
    @DisplayName("Should keep only the keys that the code uses")
    void shouldUseEveryKey() throws IOException {
        final String code = sources();
        final List<String> unused = new ArrayList<>(keys("en"));
        unused.removeIf(key -> code.contains('"' + key + '"'));

        assertThat(unused).isEmpty();
    }

    @Test
    @DisplayName("Should define every key of the sign-in and registration pages")
    void shouldDefineAuthKeys() throws IOException {
        final List<String> used = Arrays.stream(AuthConstants.class.getFields())
                .map(Field::getName)
                .filter(name -> name.endsWith("_KEY"))
                .map(name -> (String) ReflectionTestUtils.getField(AuthConstants.class, name))
                .toList();

        assertThat(used).isNotEmpty();
        assertThat(keys("en")).containsAll(used);
    }

    private static List<String> keys(final String language) throws IOException {
        final List<String> keys = new ArrayList<>();
        for (final String line : Files.readAllLines(MESSAGES.resolve("messages_" + language + ".properties"))) {
            if (!line.isBlank() && !line.startsWith("#")) {
                keys.add(line.substring(0, line.indexOf('=')).trim());
            }
        }
        return keys;
    }

    private static String sources() throws IOException {
        final StringBuilder code = new StringBuilder();
        try (Stream<Path> paths = Files.walk(SOURCE_ROOT)) {
            for (final Path path : paths.filter(Files::isRegularFile).toList()) {
                code.append(Files.readString(path));
            }
        }
        return code.toString();
    }
}
