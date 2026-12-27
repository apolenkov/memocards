package org.apolenkov.application.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.Component;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.notification.Notification;
import com.vaadin.flow.internal.CurrentInstance;
import com.vaadin.flow.router.QueryParameters;
import com.vaadin.flow.server.Command;
import com.vaadin.flow.server.VaadinRequest;
import com.vaadin.flow.server.VaadinResponse;
import com.vaadin.flow.server.VaadinService;
import com.vaadin.flow.server.VaadinServletRequest;
import com.vaadin.flow.server.VaadinServletResponse;
import com.vaadin.flow.server.VaadinSession;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import org.apolenkov.application.config.vaadin.AppI18NProvider;
import org.mockito.Answers;

/**
 * A current Vaadin UI for screen tests, without a browser and a server. Components and dialogs really attach to it,
 * the routes a screen opens are recorded instead of followed, and queued UI work runs at once. The texts are the
 * English ones of the application.
 */
public final class TestUi implements AutoCloseable {

    // CurrentInstance holds weak references. Keep both wrappers alive for the whole test.
    private final VaadinServletRequest vaadinRequest = mock(VaadinServletRequest.class);
    private final VaadinServletResponse vaadinResponse = mock(VaadinServletResponse.class);
    private final RecordingUi recorder = new RecordingUi();
    private final VaadinSession session = mock(VaadinSession.class, Answers.RETURNS_DEEP_STUBS);

    /**
     * Creates the UI and makes it the current one.
     */
    public TestUi() {
        final VaadinService service = mock(VaadinService.class, Answers.RETURNS_DEEP_STUBS);
        when(service.getInstantiator().getI18NProvider()).thenReturn(new AppI18NProvider());
        VaadinService.setCurrent(service);
        when(session.hasLock()).thenReturn(true);
        when(session.getService()).thenReturn(service);
        recorder.getInternals().setSession(session);
        recorder.setLocale(Locale.ENGLISH);
        VaadinSession.setCurrent(session);
        UI.setCurrent(recorder);
    }

    /**
     * Attaches a component, as opening its route or dialog does.
     *
     * @param component component to attach
     * @param <T> component type
     * @return the same component
     */
    public <T extends Component> T show(final T component) {
        recorder.add(component);
        return component;
    }

    /**
     * Detaches a component, as leaving its route does.
     *
     * @param component component to detach
     */
    public void hide(final Component component) {
        recorder.remove(component);
    }

    /**
     * Returns the only open component of a type, such as the dialog that a button has just opened.
     *
     * @param type wanted component class
     * @param <T> wanted component type
     * @return the component
     */
    public <T extends Component> T only(final Class<T> type) {
        final List<T> found = all(type);
        assertThat(found).as("open " + type.getSimpleName()).hasSize(1);
        return found.getFirst();
    }

    /**
     * Returns every attached component of a type, opened dialogs and notifications included.
     *
     * @param type wanted component class
     * @param <T> wanted component type
     * @return the components
     */
    public <T extends Component> List<T> all(final Class<T> type) {
        // Opened dialogs and notifications attach right before the response
        recorder.getInternals().getStateTree().runExecutionsBeforeClientResponse();
        return ComponentTree.findAll(recorder, type);
    }

    /**
     * Clicks the button with the given translation key.
     *
     * @param root component to search from
     * @param key translation key of the button text
     */
    public void click(final Component root, final String key) {
        final String text = text(key);
        ComponentTree.click(ComponentTree.findAll(root, Button.class).stream()
                .filter(button -> text.equals(button.getText()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No button with text " + text)));
    }

    /**
     * Returns the text that a component shows for a translation key.
     *
     * @param key translation key
     * @param params values of the text
     * @return the text
     */
    public String text(final String key, final Object... params) {
        return recorder.getTranslation(key, params);
    }

    /**
     * Returns the texts of the notifications shown so far.
     *
     * @return the texts
     */
    public List<String> notifications() {
        return all(Notification.class).stream()
                .map(notification -> notification.getElement().getProperty("text"))
                .toList();
    }

    /**
     * Returns the routes that were opened, with their query parameters.
     *
     * @return the routes in the order of the navigation
     */
    public List<String> routes() {
        return List.copyOf(recorder.routes);
    }

    /**
     * Returns the session of the UI.
     *
     * @return the mocked session
     */
    public VaadinSession currentSession() {
        return session;
    }

    /**
     * Sets the HTTP request and response that the screen is served with.
     *
     * @param request servlet request
     * @param response servlet response
     */
    public void serve(final HttpServletRequest request, final HttpServletResponse response) {
        when(vaadinRequest.getHttpServletRequest()).thenReturn(request);
        when(vaadinResponse.getHttpServletResponse()).thenReturn(response);
        CurrentInstance.set(VaadinRequest.class, vaadinRequest);
        CurrentInstance.set(VaadinResponse.class, vaadinResponse);
    }

    @Override
    public void close() {
        CurrentInstance.clearAll();
    }

    private static final class RecordingUi extends UI {

        private final transient List<String> routes = new ArrayList<>();

        @Override
        public void navigate(final String location) {
            routes.add(location);
        }

        @Override
        public void navigate(final String location, final QueryParameters queryParameters) {
            routes.add(location + "?" + queryParameters.getQueryString());
        }

        @Override
        public Future<Void> access(final Command command) {
            command.execute();
            return CompletableFuture.completedFuture(null);
        }
    }
}
