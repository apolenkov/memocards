package org.apolenkov.application.views.core.navigation;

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
public final class BuildStamp extends Span implements LocaleChangeObserver {

    private static final String UNKNOWN = "unknown";

    private final Properties build;
    private final boolean compactOnNarrow;

    /** Creates the full label used at the bottom of the mobile menu. */
    public BuildStamp() {
        this(load(), false);
    }

    /**
     * Creates a label that fits in the desktop navigation beside the language picker.
     *
     * @return desktop build identity
     */
    public static BuildStamp desktop() {
        return new BuildStamp(load(), true);
    }

    BuildStamp(final Properties metadata, final boolean compact) {
        build = metadata;
        compactOnNarrow = compact;
        addClassName("build-label");
        if (compact) {
            addClassName("build-label-desktop");
        }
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
        final String sha = build.getProperty("sha", UNKNOWN);
        final String state = build.getProperty("state", UNKNOWN);
        if (!sha.matches("[a-f0-9]{7}") || !("clean".equals(state) || "dirty".equals(state))) {
            showUnknown();
            return;
        }
        try {
            final String time = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm", locale)
                    .withZone(ZoneOffset.UTC)
                    .format(Instant.parse(build.getProperty("builtAt", UNKNOWN)));
            final boolean dirty = "dirty".equals(state);
            final String full = getTranslation(dirty ? "main.build.dirty" : "main.build", sha, time);
            final String compact = getTranslation(dirty ? "main.build.shortDirty" : "main.build.short", sha);
            showLabel(full, compact);
        } catch (DateTimeParseException ex) {
            showUnknown();
        }
    }

    private void showUnknown() {
        final String unknown = getTranslation("main.build.unknown");
        showLabel(unknown, unknown);
    }

    private void showLabel(final String full, final String compact) {
        getElement().setAttribute("title", full);
        if (compactOnNarrow) {
            removeAll();
            final Span fullLabel = new Span(full);
            fullLabel.addClassName("build-label-full");
            final Span shortLabel = new Span(compact);
            shortLabel.addClassName("build-label-short");
            shortLabel.getElement().setAttribute("aria-hidden", "true");
            add(fullLabel, shortLabel);
        } else {
            setText(full);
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
