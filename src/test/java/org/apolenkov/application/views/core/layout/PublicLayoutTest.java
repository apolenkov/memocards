package org.apolenkov.application.views.core.layout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.applayout.DrawerToggle;
import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.dom.Element;
import com.vaadin.flow.router.AfterNavigationEvent;
import org.apolenkov.application.domain.usecase.UserUseCase;
import org.apolenkov.application.service.settings.UserSettingsService;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.core.constants.CoreConstants;
import org.apolenkov.application.views.core.navigation.BuildStamp;
import org.apolenkov.application.views.core.navigation.DesktopNavigationBar;
import org.apolenkov.application.views.core.navigation.LanguageSwitcher;
import org.apolenkov.application.views.core.navigation.MobileLanguageSwitcher;
import org.apolenkov.application.views.core.navigation.MobileNavigationMenu;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Frame around every screen")
class PublicLayoutTest {

    private final UserUseCase users = mock(UserUseCase.class);
    private final UserSettingsService settings = mock(UserSettingsService.class);
    private final MobileNavigationMenu mobileMenu = mock(MobileNavigationMenu.class);
    private final DesktopNavigationBar desktopMenu = mock(DesktopNavigationBar.class);

    private TestUi screen;
    private PublicLayout layout;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        final Element mobileElement = new Element("div");
        final Element desktopElement = new Element("div");
        when(mobileMenu.getElement()).thenReturn(mobileElement);
        when(desktopMenu.getElement()).thenReturn(desktopElement);
        layout = new PublicLayout(
                new LanguageSwitcher(users, settings),
                new MobileLanguageSwitcher(users, settings),
                mobileMenu,
                desktopMenu);
        ReflectionTestUtils.invokeMethod(layout, "init");
    }

    @AfterEach
    void tearDown() {
        screen.close();
    }

    @Test
    @DisplayName("The frame opens with a closed drawer, a link home and both language lists")
    void showsFrame() {
        layout.setDrawerOpened(true);

        screen.show(layout);

        assertThat(layout.isDrawerOpened()).isFalse();
        assertThat(ComponentTree.findAll(layout, DrawerToggle.class)).hasSize(1);
        assertThat(ComponentTree.findAll(layout, BuildStamp.class))
                .singleElement()
                .satisfies(stamp -> {
                    assertThat(stamp.hasClassName("build-label-desktop")).isTrue();
                    assertThat(stamp.getParent().orElseThrow().getElement().getClassList())
                            .contains(CoreConstants.MAIN_LAYOUT_RIGHT_CLASS);
                });
        assertThat(ComponentTree.findAll(layout, Anchor.class))
                .extracting(Anchor::getHref)
                .containsExactly("/");
        assertThat(ComponentTree.findAll(layout, LanguageSwitcher.class)).hasSize(1);
        assertThat(ComponentTree.findAll(layout, MobileLanguageSwitcher.class)).hasSize(1);
    }

    @Test
    @DisplayName("Every navigation styles the new screen and lets both menus follow the sign-in state")
    void navigationRefreshesMenus() {
        final Div content = new Div();
        layout.setContent(content);

        layout.afterNavigation(mock(AfterNavigationEvent.class));

        assertThat(content.hasClassName(CoreConstants.APP_CONTENT_CLASS)).isTrue();
        verify(desktopMenu).refreshMenuIfNeeded();
        verify(mobileMenu).refreshMenuIfNeeded();
    }
}
