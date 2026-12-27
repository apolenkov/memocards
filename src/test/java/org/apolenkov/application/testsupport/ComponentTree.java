package org.apolenkov.application.testsupport;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.HasValue;
import com.vaadin.flow.component.button.Button;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.test.util.ReflectionTestUtils;

/**
 * Looks into a server-side Vaadin component tree and clicks its buttons, without a browser.
 */
public final class ComponentTree {

    private ComponentTree() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Finds all components of a type in the order they were added.
     *
     * @param root component to search from
     * @param type wanted component class
     * @param <T> wanted component type
     * @return matching descendants, including the root itself
     */
    public static <T extends Component> List<T> findAll(final Component root, final Class<T> type) {
        return flatten(root).filter(type::isInstance).map(type::cast).toList();
    }

    /**
     * Fires the server-side click listeners of a button.
     *
     * @param button button to click
     */
    public static void click(final Button button) {
        ComponentUtil.fireEvent(button, new ClickEvent<>(button));
    }

    private static Stream<Component> flatten(final Component component) {
        return Stream.concat(Stream.of(component), component.getChildren().flatMap(ComponentTree::flatten));
    }

    /**
     * Sets the value of a field that was found by its class, where the type of the value is not known.
     *
     * @param field field to change
     * @param value new value
     */
    public static void setValue(final HasValue<?, ?> field, final Object value) {
        ReflectionTestUtils.invokeMethod(field, "setValue", value);
    }
}
