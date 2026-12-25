package org.apolenkov.application.views.landing.components;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockStatic;

import com.vaadin.flow.component.ClickEvent;
import com.vaadin.flow.component.ComponentUtil;
import com.vaadin.flow.component.UI;
import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.H1;
import com.vaadin.flow.component.html.Image;
import com.vaadin.flow.component.html.Paragraph;
import java.util.List;
import org.apolenkov.application.config.security.SecurityConstants;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.landing.constants.LandingConstants;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

@DisplayName("Landing hero section")
class HeroSectionTest {

    private MockedStatic<NavigationHelper> navigation;

    @BeforeEach
    void setUp() {
        navigation = mockStatic(NavigationHelper.class);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        navigation.close();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("The hero carries the app title, the subtitle and the image caption")
    void carriesTitleSubtitleAndCaption() {
        final HeroSection hero = new HeroSection(null);

        assertThat(ComponentTree.findAll(hero, H1.class))
                .filteredOn(h1 -> h1.hasClassName(LandingConstants.LANDING_HERO_TITLE_CLASS))
                .extracting(H1::getText)
                .containsExactly(hero.getTranslation(LandingConstants.APP_TITLE_KEY));
        assertThat(ComponentTree.findAll(hero, Paragraph.class))
                .filteredOn(paragraph -> paragraph.hasClassName(LandingConstants.LANDING_HERO_SUBTITLE_CLASS))
                .extracting(Paragraph::getText)
                .containsExactly(hero.getTranslation(LandingConstants.LANDING_SUBTITLE_KEY));
        assertThat(image(hero).getAlt()).contains(hero.getTranslation(LandingConstants.LANDING_HERO_ALT_KEY));
    }

    @Test
    @DisplayName("An anonymous visitor gets login and register, each opening its page")
    void anonymousVisitorGetsBothEntryButtons() {
        final HeroSection hero = new HeroSection(new AnonymousAuthenticationToken(
                "anonymous", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));

        final List<Button> buttons = ComponentTree.findAll(hero, Button.class);

        assertThat(buttons).hasSize(2);
        ComponentTree.click(buttons.getFirst());
        ComponentTree.click(buttons.get(1));

        navigation.verify(NavigationHelper::navigateToLogin);
        navigation.verify(NavigationHelper::navigateToRegister);
    }

    @Test
    @DisplayName("A signed-in user gets one button and it opens the decks")
    void signedInUserOpensDecks() {
        final HeroSection hero = new HeroSection(user());

        final List<Button> buttons = ComponentTree.findAll(hero, Button.class);

        assertThat(buttons).hasSize(1);
        assertThat(buttons.getFirst().getText())
                .isEqualTo(hero.getTranslation(LandingConstants.LANDING_GO_TO_DECKS_KEY));

        ComponentTree.click(buttons.getFirst());

        navigation.verify(NavigationHelper::navigateToDecks);
    }

    @Test
    @DisplayName("A signed-in visitor without the user role gets no action button")
    void visitorWithoutUserRoleGetsNoButton() {
        final Authentication admin = new UsernamePasswordAuthenticationToken(
                "admin", "n/a", List.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_ADMIN)));

        assertThat(ComponentTree.findAll(new HeroSection(admin), Button.class)).isEmpty();
    }

    @Test
    @DisplayName("Clicking the hero image while anonymous opens the sign-in page")
    void imageClickWhileAnonymousOpensLogin() {
        final HeroSection hero = new HeroSection(null);

        clickHeroImage(hero);

        navigation.verify(NavigationHelper::navigateToLogin);
    }

    @Test
    @DisplayName("Clicking the hero image after sign-in opens the decks")
    void imageClickAfterSignInOpensDecks() {
        final HeroSection hero = new HeroSection(null);
        SecurityContextHolder.getContext().setAuthentication(user());

        clickHeroImage(hero);

        navigation.verify(NavigationHelper::navigateToDecks);
    }

    @Test
    @DisplayName("After the hero leaves the page its image stops reacting")
    void detachedImageStopsReacting() {
        final HeroSection hero = new HeroSection(null);
        final UI attachedUi = new UI();
        attachedUi.add(hero);

        attachedUi.remove(hero);
        clickHeroImage(hero);

        assertThat(hero.isAttached()).isFalse();
        navigation.verifyNoInteractions();
    }

    private static Authentication user() {
        return new UsernamePasswordAuthenticationToken(
                "user", "n/a", List.of(new SimpleGrantedAuthority(SecurityConstants.ROLE_USER)));
    }

    private static Image image(final HeroSection hero) {
        return ComponentTree.findAll(hero, Image.class).getFirst();
    }

    private static void clickHeroImage(final HeroSection hero) {
        final Image heroImage = image(hero);
        ComponentUtil.fireEvent(heroImage, new ClickEvent<>(heroImage));
    }
}
