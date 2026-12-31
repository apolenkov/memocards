package org.apolenkov.application.views.core.navigation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.assertArg;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.combobox.ComboBox;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Locale;
import org.apolenkov.application.config.constants.LocaleConstants;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.model.User;
import org.apolenkov.application.service.settings.UserSettingsService;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("Language choice in the desktop and the mobile menu")
class LanguageChoiceTest {

    private static final long USER_ID = 7L;

    private final UserUseCase users = mock(UserUseCase.class);
    private final UserSettingsService settings = mock(UserSettingsService.class);
    private final HttpServletRequest httpRequest = mock(HttpServletRequest.class);
    private final HttpServletResponse httpResponse = mock(HttpServletResponse.class);

    private TestUi screen;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        when(users.getCurrentUser()).thenReturn(new User(USER_ID, "ann@example.com", "Ann"));
        screen.serve(httpRequest, httpResponse);
    }

    @AfterEach
    void tearDown() {
        MenuRoles.signOut();
        screen.close();
    }

    @ParameterizedTest(name = "mobile menu: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("A signed-in reader's choice is kept in the session, in a protected cookie and in the profile")
    void keepsChoice(final boolean mobile) {
        MenuRoles.signIn(MenuRoles.USER);
        final ComboBox<?> languages = open(mobile);

        ComponentTree.setValue(languages, screen.text(CoreConstants.LANGUAGE_RU_KEY));

        final Locale russian = Locale.forLanguageTag("ru");
        verify(screen.currentSession()).setAttribute(LocaleConstants.SESSION_LOCALE_KEY, "ru");
        verify(settings).setPreferredLocale(USER_ID, russian);
        verify(httpResponse).addCookie(assertArg(cookie -> {
            assertThat(cookie.getName()).isEqualTo(LocaleConstants.COOKIE_LOCALE_KEY);
            assertThat(cookie.getValue()).isEqualTo("ru");
            assertThat(cookie.getMaxAge()).isEqualTo(60 * 60 * 24 * 365);
            assertThat(cookie.isHttpOnly()).isTrue();
            assertThat(cookie.getSecure()).isTrue();
        }));
        assertThat(languages.getUI().orElseThrow().getLocale()).isEqualTo(russian);
    }

    @Test
    @DisplayName("A visitor's choice is not written to any profile")
    void visitorHasNoProfile() {
        ComponentTree.setValue(open(false), screen.text(CoreConstants.LANGUAGE_ES_KEY));

        verify(screen.currentSession()).setAttribute(LocaleConstants.SESSION_LOCALE_KEY, "es");
        verifyNoInteractions(settings);
    }

    @ParameterizedTest(name = "mobile menu: {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("The language of the cookie is selected and moved to the session")
    void readsCookie(final boolean mobile) {
        final Cookie other = new Cookie("other", "ru");
        other.setSecure(true);
        final Cookie locale = new Cookie(LocaleConstants.COOKIE_LOCALE_KEY, "es");
        locale.setSecure(true);
        when(httpRequest.getCookies()).thenReturn(new Cookie[] {other, locale});

        assertThat((Object) open(mobile).getValue()).isEqualTo(screen.text(CoreConstants.LANGUAGE_ES_KEY));
        verify(screen.currentSession()).setAttribute(LocaleConstants.SESSION_LOCALE_KEY, "es");
    }

    @Test
    @DisplayName("The language of the session wins over the cookie")
    void sessionWins() {
        when(screen.currentSession().getAttribute(LocaleConstants.SESSION_LOCALE_KEY))
                .thenReturn("ru");

        assertThat((Object) open(false).getValue()).isEqualTo(screen.text(CoreConstants.LANGUAGE_RU_KEY));
        verify(httpRequest, never()).getCookies();
    }

    private ComboBox<?> open(final boolean mobile) {
        final BaseLanguageSwitcher switcher =
                mobile ? new MobileLanguageSwitcher(users, settings) : new LanguageSwitcher(users, settings);
        screen.show(switcher);
        return ComponentTree.findAll(switcher, ComboBox.class).getFirst();
    }
}
