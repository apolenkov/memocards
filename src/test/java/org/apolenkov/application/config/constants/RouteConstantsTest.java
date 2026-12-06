package org.apolenkov.application.config.constants;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RouteConstants")
class RouteConstantsTest {

    @Test
    @DisplayName("Should hide the token of a password reset link")
    void shouldHideResetToken() {
        assertEquals("reset-password/***", RouteConstants.maskForLog("reset-password/958cea41-feab"));
        assertEquals("reset-password/***", RouteConstants.maskForLog("/reset-password/958cea41-feab"));
    }

    @Test
    @DisplayName("Should keep other routes as they are")
    void shouldKeepOtherRoutes() {
        assertEquals("decks/12", RouteConstants.maskForLog("decks/12"));
        assertEquals("reset-password", RouteConstants.maskForLog("reset-password"));
        assertEquals("", RouteConstants.maskForLog(""));
    }

    @Test
    @DisplayName("Should accept null")
    void shouldAcceptNull() {
        assertNull(RouteConstants.maskForLog(null));
    }
}
