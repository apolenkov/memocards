package org.apolenkov.application.views.core.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.Location;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Error page recovery")
class ErrorViewTest {

    @Test
    @DisplayName("A production error displays a general explanation and working recovery actions")
    void productionErrorOffersRecovery() {
        final ErrorView view = createView();
        final BeforeEnterEvent event = event("error?from=decks&error=Example&message=Diagnostic");

        view.beforeEnter(event);

        assertThat(ComponentTree.findAll(view, H2.class))
                .extracting(H2::getText)
                .containsExactly(view.getTranslation(CoreConstants.ERROR_500_KEY));
        assertThat(ComponentTree.findAll(view, Span.class))
                .extracting(Span::getText)
                .contains(view.getTranslation(CoreConstants.ERROR_500_DESCRIPTION_KEY));
        assertThat(ComponentTree.findAll(view, ErrorDevInfo.class))
                .hasSize(1)
                .allSatisfy(info -> assertThat(info.isVisible()).isFalse());
        try (MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            ComponentTree.click(button(view, CoreConstants.ERROR_TRY_AGAIN_KEY));
            ComponentTree.click(button(view, CoreConstants.ERROR_GO_HOME_KEY));

            navigation.verify(() -> NavigationHelper.navigateTo("decks"));
            navigation.verify(NavigationHelper::navigateToHome);
        }
    }

    @Test
    @DisplayName("Opening the error page without an error returns home")
    void emptyErrorRouteGoesHome() {
        final ErrorView view = createView();
        final BeforeEnterEvent event = event("error");

        try (MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            view.beforeEnter(event);

            navigation.verify(() -> NavigationHelper.forwardToHome(event));
            assertThat(ComponentTree.findAll(view, Button.class)).isEmpty();
        }
    }

    private static ErrorView createView() {
        final ErrorView view = new ErrorView(new MockEnvironment());
        ReflectionTestUtils.invokeMethod(view, "initializeUI");
        return view;
    }

    private static BeforeEnterEvent event(final String route) {
        final BeforeEnterEvent event = mock(BeforeEnterEvent.class);
        when(event.getLocation()).thenReturn(new Location(route));
        return event;
    }

    private static Button button(final ErrorView view, final String key) {
        return ComponentTree.findAll(view, Button.class).stream()
                .filter(candidate -> view.getTranslation(key).equals(candidate.getText()))
                .findFirst()
                .orElseThrow();
    }
}
