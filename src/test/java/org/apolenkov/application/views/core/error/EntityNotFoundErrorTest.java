package org.apolenkov.application.views.core.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mockStatic;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Paragraph;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

@DisplayName("Entity not found screen")
class EntityNotFoundErrorTest {

    @Test
    @DisplayName("A custom message replaces the default description")
    void showsCustomMessage() {
        final List<Paragraph> paragraphs = ComponentTree.findAll(
                new EntityNotFoundError("42", "decks", "No such deck").getContent(), Paragraph.class);

        assertThat(paragraphs.getFirst().getText()).isEqualTo("No such deck");
    }

    @Test
    @DisplayName("The back button runs the custom action when one is given")
    void backButtonRunsCustomAction() {
        final AtomicBoolean wentBack = new AtomicBoolean();
        final List<Button> buttons = ComponentTree.findAll(
                new EntityNotFoundError("42", "decks", null, () -> wentBack.set(true)).getContent(), Button.class);

        ComponentTree.click(buttons.getFirst());

        assertThat(wentBack).isTrue();
    }

    @Test
    @DisplayName("Without a custom action the buttons open the back route and the home page")
    void buttonsNavigateByDefault() {
        try (MockedStatic<NavigationHelper> navigation = mockStatic(NavigationHelper.class)) {
            final List<Button> buttons =
                    ComponentTree.findAll(new EntityNotFoundError("42", "decks", null).getContent(), Button.class);

            ComponentTree.click(buttons.getFirst());
            ComponentTree.click(buttons.get(1));

            navigation.verify(() -> NavigationHelper.navigateTo(eq("decks")));
            navigation.verify(NavigationHelper::navigateToHome);
        }
    }
}
