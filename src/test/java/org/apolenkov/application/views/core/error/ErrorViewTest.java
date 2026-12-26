package org.apolenkov.application.views.core.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.Location;
import com.vaadin.flow.router.QueryParameters;
import java.util.List;
import java.util.Map;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.apolenkov.application.views.landing.pages.LandingView;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("ErrorView")
class ErrorViewTest {

    private static final Map<String, String> ERROR = Map.of(
            CoreConstants.FROM_PARAM, "decks",
            CoreConstants.ERROR_PARAM, "IllegalStateException",
            CoreConstants.MESSAGE_PARAM, "<b>Connection</b>  lost",
            CoreConstants.ID_PARAM, "42");

    private TestUi screen;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("In production the reader sees a general text and no details of the failure")
    void productionHidesDetails() {
        final ErrorView view = open("prod", enter(ERROR));

        assertThat(ComponentTree.findAll(view, H2.class))
                .extracting(H2::getText)
                .containsExactly(screen.text(CoreConstants.ERROR_500_KEY));
        assertThat(details(view).isVisible()).isFalse();
        assertThat(ComponentTree.findAll(view, Span.class))
                .extracting(Span::getText)
                .noneMatch(text -> text.contains("Connection"));
    }

    @Test
    @DisplayName("In development the details are shown without markup")
    void developmentShowsCleanDetails() {
        final ErrorView view = open("dev", enter(ERROR));

        assertThat(details(view).isVisible()).isTrue();
        assertThat(ComponentTree.findAll(details(view), Span.class))
                .extracting(Span::getText)
                .contains(
                        screen.text(CoreConstants.ERROR_TYPE_KEY) + ": IllegalStateException",
                        screen.text(CoreConstants.ERROR_MESSAGE_KEY) + ": bConnection/b lost",
                        screen.text(CoreConstants.ERROR_CURRENT_ROUTE_KEY) + ": decks",
                        screen.text(CoreConstants.ERROR_ID_KEY) + ": 42");
    }

    @Test
    @DisplayName("The buttons lead home and back to the screen that failed")
    void buttonsLeaveTheScreen() {
        final ErrorView view = open("prod", enter(ERROR));

        screen.click(view, CoreConstants.ERROR_GO_HOME_KEY);
        screen.click(view, CoreConstants.ERROR_TRY_AGAIN_KEY);

        assertThat(screen.routes()).containsExactly("", "decks");
    }

    @Test
    @DisplayName("Opened without an error the screen sends the reader home")
    void withoutErrorGoesHome() {
        final BeforeEnterEvent event = enter(Map.of());

        open("prod", event);

        verify(event).forwardTo(LandingView.class);
    }

    @Test
    @DisplayName("With an error the reader stays on the screen")
    void withErrorStays() {
        final BeforeEnterEvent event = enter(ERROR);

        open("prod", event);

        verify(event, never()).forwardTo(LandingView.class);
    }

    private ErrorView open(final String profile, final BeforeEnterEvent event) {
        final MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles(profile);
        final ErrorView view = new ErrorView(environment);
        ReflectionTestUtils.invokeMethod(view, "initializeUI");
        screen.show(view);
        view.beforeEnter(event);
        return view;
    }

    private static VerticalLayout details(final ErrorView view) {
        return ComponentTree.findAll(view, VerticalLayout.class).stream()
                .filter(layout -> layout.hasClassName(CoreConstants.ERROR_DEV_CONTAINER_CLASS))
                .findFirst()
                .orElseThrow();
    }

    private static BeforeEnterEvent enter(final Map<String, String> parameters) {
        final BeforeEnterEvent event = mock(BeforeEnterEvent.class);
        when(event.getLocation()).thenReturn(new Location(List.of("error-page"), QueryParameters.simple(parameters)));
        return event;
    }
}
