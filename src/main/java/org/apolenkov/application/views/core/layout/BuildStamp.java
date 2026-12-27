package org.apolenkov.application.views.core.layout;

import com.vaadin.flow.component.AttachEvent;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.i18n.LocaleChangeEvent;
import com.vaadin.flow.i18n.LocaleChangeObserver;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Properties;

/** Displays the identity embedded in the application at build time. */
final class BuildStamp extends Span implements LocaleChangeObserver {

    private final Properties build;

    BuildStamp() {
        this(load());
    }

    BuildStamp(final Properties metadata) {
        build = metadata;
        addClassName("build-label");
    }

    @Override
    protected void onAttach(final AttachEvent event) {
        super.onAttach(event);
        render(event.getUI().getLocale());
    }

    /**
     * Updates the build text when the application language changes.
     *
     * @param event locale change event
     */
    @Override
    public void localeChange(final LocaleChangeEvent event) {
        render(event.getLocale());
    }

    private void render(final Locale locale) {
        final String sha = build.getProperty("sha", "unknown");
        final String state = build.getProperty("state", "unknown");
        if (!sha.matches("[a-f0-9]{7}") || !("clean".equals(state) || "dirty".equals(state))) {
            setText(getTranslation("main.build.unknown"));
            return;
        }
        try {
            final String time = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm", locale)
                    .withZone(ZoneOffset.UTC)
                    .format(Instant.parse(build.getProperty("builtAt", "unknown")));
            setText(getTranslation("dirty".equals(state) ? "main.build.dirty" : "main.build", sha, time));
        } catch (DateTimeParseException ex) {
            setText(getTranslation("main.build.unknown"));
        }
    }

    private static Properties load() {
        final Properties values = new Properties();
        try (InputStream input = BuildStamp.class.getResourceAsStream("/build-label.properties")) {
            if (input != null) {
                values.load(input);
            }
        } catch (IOException ex) {
            return new Properties();
        }
        return values;
    }
}
