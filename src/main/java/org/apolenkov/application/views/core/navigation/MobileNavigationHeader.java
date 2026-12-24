package org.apolenkov.application.views.core.navigation;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.button.ButtonVariant;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H4;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.icon.VaadinIcon;
import org.apolenkov.application.config.vaadin.VaadinApplicationShell;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.apolenkov.application.views.shared.utils.ButtonHelper;

/**
 * Header of the mobile drawer: favicon, application title and close button.
 */
final class MobileNavigationHeader {

    private MobileNavigationHeader() {
        throw new UnsupportedOperationException("Utility class");
    }

    /**
     * Creates the header section.
     *
     * @param appTitle translated application title
     * @param closeLabel translated accessible name of the close button
     * @param onClose closes the drawer
     * @return configured header section
     */
    static Div create(final String appTitle, final String closeLabel, final Runnable onClose) {
        final Div header = new Div();
        header.addClassName(CoreConstants.MOBILE_NAV_HEADER_CLASS);

        // Left: Favicon + Title
        final Div leftSection = new Div();
        leftSection.addClassName(CoreConstants.MOBILE_NAV_HEADER_LEFT_CLASS);

        final Image favicon = createFavicon(appTitle);
        leftSection.add(favicon);

        final H4 title = new H4(appTitle);
        title.addClassName(CoreConstants.MOBILE_NAV_TITLE_CLASS);
        leftSection.add(title);

        // Right: Close button
        final Div rightSection = new Div();
        rightSection.addClassName(CoreConstants.MOBILE_NAV_HEADER_RIGHT_CLASS);

        final Button closeButton = createCloseButton(closeLabel, onClose);
        rightSection.add(closeButton);

        header.add(leftSection, rightSection);
        return header;
    }

    private static Image createFavicon(final String appTitle) {
        final Image favicon = new Image();
        favicon.setSrc(VaadinApplicationShell.ResourcePaths.FAVICON_SVG);
        favicon.setAlt(appTitle);
        favicon.addClassName(CoreConstants.MOBILE_NAV_FAVICON_CLASS);
        return favicon;
    }

    private static Button createCloseButton(final String closeLabel, final Runnable onClose) {
        final Button closeButton =
                ButtonHelper.createButton("", VaadinIcon.CLOSE, e -> onClose.run(), ButtonVariant.LUMO_TERTIARY_INLINE);

        closeButton.addClassName(CoreConstants.MOBILE_NAV_CLOSE_BUTTON_CLASS);
        closeButton.getElement().setAttribute(CoreConstants.DATA_TEST_ID_ATTRIBUTE, CoreConstants.NAV_CLOSE_TEST_ID);

        // Accessibility improvements
        closeButton.getElement().setAttribute(MobileNavigationMenu.ARIA_LABEL_ATTRIBUTE, closeLabel);
        closeButton.getElement().setAttribute(MobileNavigationMenu.ROLE_ATTRIBUTE, MobileNavigationMenu.BUTTON_ROLE);
        closeButton
                .getElement()
                .setAttribute(MobileNavigationMenu.TABINDEX_ATTRIBUTE, MobileNavigationMenu.TABINDEX_VALUE);

        return closeButton;
    }
}
