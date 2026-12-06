package org.apolenkov.application.infrastructure.repository.jdbc.sql;

/**
 * Builds LIKE and ILIKE patterns from text typed by a user.
 * PostgreSQL uses the backslash as the default escape character, so no ESCAPE clause is needed.
 */
public final class SqlLike {

    /**
     * Builds a pattern that matches rows containing the text, with {@code %}, {@code _} and {@code \}
     * in the text taken literally.
     *
     * @param text text typed by the user, already trimmed
     * @return pattern for LIKE or ILIKE
     */
    public static String contains(final String text) {
        return "%" + text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    /**
     * Private constructor to prevent instantiation.
     */
    private SqlLike() {
        // Utility class - prevent instantiation
    }
}
