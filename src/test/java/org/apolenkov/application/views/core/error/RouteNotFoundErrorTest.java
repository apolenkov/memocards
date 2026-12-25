package org.apolenkov.application.views.core.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.HasText;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.ErrorParameter;
import com.vaadin.flow.router.NotFoundException;
import com.vaadin.flow.server.VaadinSession;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Not found screen")
class RouteNotFoundErrorTest {

    @Test
    @DisplayName("A missing route is answered with the 404 status")
    void answersNotFoundStatus() {
        final RouteNotFoundError view = new RouteNotFoundError();

        final int status = view.setErrorParameter(
                mock(BeforeEnterEvent.class),
                new ErrorParameter<>(NotFoundException.class, new NotFoundException("no such route")));

        assertThat(status).isEqualTo(HttpServletResponse.SC_NOT_FOUND);
    }

    @Test
    @DisplayName("The screen carries the code, the title, the description and both suggestions")
    void showsFullTextContent() {
        final RouteNotFoundError view = initialized();

        assertThat(ComponentTree.findAll(view, Div.class))
                .filteredOn(div -> div.hasClassName(CoreConstants.NOT_FOUND_CONTAINER_CLASS))
                .singleElement()
                .satisfies(container -> {
                    assertThat(container.hasClassName(CoreConstants.SURFACE_PANEL_CLASS))
                            .isTrue();
                    assertThat(container.hasClassName(CoreConstants.TEXT_CENTER_CLASS))
                            .isTrue();
                });

        assertThat(textOf(view, H1.class, CoreConstants.NOT_FOUND_CODE_CLASS))
                .isEqualTo(view.getTranslation(CoreConstants.ERROR_404_KEY));
        assertThat(textOf(view, H2.class, CoreConstants.NOT_FOUND_TITLE_CLASS))
                .isEqualTo(view.getTranslation(CoreConstants.ERROR_404_TITLE_KEY));
        assertThat(textOf(view, Paragraph.class, CoreConstants.NOT_FOUND_DESCRIPTION_CLASS))
                .isEqualTo(view.getTranslation(CoreConstants.ERROR_404_DESCRIPTION_KEY));
        assertThat(textOf(view, Paragraph.class, CoreConstants.NOT_FOUND_SUGGESTION_CLASS))
                .isEqualTo(view.getTranslation(CoreConstants.ERROR_404_SUGGESTION_KEY));
        assertThat(textOf(view, Paragraph.class, CoreConstants.NOT_FOUND_GO_HOME_SUGGESTION_CLASS))
                .isEqualTo(view.getTranslation(CoreConstants.ERROR_404_GO_HOME_KEY));
    }

    @Test
    @DisplayName("The home button opens the landing page")
    void homeButtonOpensLanding() {
        try (MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            final RouteNotFoundError view = initialized();

            ComponentTree.click(buttons(view).getFirst());

            navigation.verify(NavigationHelper::navigateToHome);
        }
    }

    @Test
    @DisplayName("The back button goes back in the browser history, not to the home page")
    void backButtonGoesBackInHistory() {
        try (MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            final RouteNotFoundError view = initialized();
            final UI browserTab = new UI();
            browserTab.getInternals().setSession(mock(VaadinSession.class));
            browserTab.add(view);

            ComponentTree.click(buttons(view).get(1));
            browserTab.getInternals().getStateTree().runExecutionsBeforeClientResponse();

            assertThat(browserTab.getInternals().dumpPendingJavaScriptInvocations())
                    .anyMatch(call -> call.getInvocation().getExpression().contains("history.back"));

            navigation.verify(NavigationHelper::navigateToHome, never());
        }
    }

    @Test
    @DisplayName("Both buttons carry the home and the back captions")
    void buttonsHaveExpectedCaptions() {
        final RouteNotFoundError view = initialized();

        final List<Button> buttons = buttons(view);

        assertThat(buttons.getFirst().getText()).isEqualTo(view.getTranslation(CoreConstants.MAIN_GO_HOME_KEY));
        assertThat(buttons.get(1).getText()).isEqualTo(view.getTranslation(CoreConstants.COMMON_BACK_KEY));
    }

    private static RouteNotFoundError initialized() {
        final RouteNotFoundError view = new RouteNotFoundError();
        ReflectionTestUtils.invokeMethod(view, "initializeUI");
        return view;
    }

    private static List<Button> buttons(final RouteNotFoundError view) {
        return ComponentTree.findAll(view, Button.class);
    }

    private static <T extends Component & HasText> String textOf(
            final Component root, final Class<T> type, final String cssClass) {
        return ComponentTree.findAll(root, type).stream()
                .filter(component -> component.hasClassName(cssClass))
                .map(HasText::getText)
                .findFirst()
                .orElseThrow();
    }
}
