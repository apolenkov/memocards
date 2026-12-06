package org.apolenkov.application.infrastructure.repository.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.apolenkov.application.infrastructure.repository.jdbc.sql.SqlLike;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("SqlLike")
class SqlLikeTest {

    @Test
    @DisplayName("Should wrap plain text in wildcards")
    void shouldWrapPlainText() {
        assertEquals("%apple%", SqlLike.contains("apple"));
    }

    @Test
    @DisplayName("Should escape percent, underscore and backslash")
    void shouldEscapeWildcards() {
        assertEquals("%100\\%%", SqlLike.contains("100%"));
        assertEquals("%a\\_b%", SqlLike.contains("a_b"));
        assertEquals("%a\\\\b%", SqlLike.contains("a\\b"));
    }
}
