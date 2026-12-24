package org.apolenkov.application.views.landing.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import java.time.LocalDateTime;
import java.util.List;
import org.apolenkov.application.domain.usecase.NewsUseCase;
import org.apolenkov.application.model.News;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.views.landing.constants.LandingConstants;
import org.apolenkov.application.views.shared.utils.NavigationHelper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("LandingView hero and news")
class LandingViewTest {

    private NewsUseCase newsService;
    private MockedStatic<NavigationHelper> navigation;

    @BeforeEach
    void setUp() {
        navigation = mockStatic(NavigationHelper.class);
        newsService = mock(NewsUseCase.class);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        navigation.close();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("News from the service render as cards with title and text")
    void rendersNewsCards() {
        when(newsService.getAllNews())
                .thenReturn(List.of(
                        new News(1L, "Release", "New practice mode", "Ann", LocalDateTime.of(2026, 1, 1, 12, 0))));

        final LandingView view = build();

        assertThat(newsCards(view)).hasSize(1);
        assertThat(ComponentTree.findAll(view, H3.class))
                .filteredOn(h3 -> h3.hasClassName(LandingConstants.LANDING_NEWS_CARD_TITLE_CLASS))
                .extracting(H3::getText)
                .containsExactly("Release");
        assertThat(ComponentTree.findAll(view, Paragraph.class))
                .filteredOn(p -> p.hasClassName(LandingConstants.LANDING_NEWS_CARD_CONTENT_CLASS))
                .extracting(Paragraph::getText)
                .containsExactly("New practice mode");
    }

    @Test
    @DisplayName("Without news the section keeps its title and shows no card")
    void showsNoCardWithoutNews() {
        when(newsService.getAllNews()).thenReturn(List.of());

        assertThat(newsCards(build())).isEmpty();
    }

    @Test
    @DisplayName("An anonymous visitor is offered login and registration, and login opens the sign-in page")
    void anonymousHeroNavigatesToLogin() {
        when(newsService.getAllNews()).thenReturn(List.of());
        final LandingView view = build();

        final List<Button> heroButtons = ComponentTree.findAll(view, Button.class);
        assertThat(heroButtons).hasSize(2);
        ComponentTree.click(heroButtons.getFirst());

        navigation.verify(NavigationHelper::navigateToLogin);
    }

    private LandingView build() {
        final LandingView view = new LandingView(newsService);
        ReflectionTestUtils.invokeMethod(view, "init");
        return view;
    }

    private static List<Div> newsCards(final LandingView view) {
        return ComponentTree.findAll(view, Div.class).stream()
                .filter(div -> div.hasClassName(LandingConstants.LANDING_NEWS_CARD_CLASS))
                .toList();
    }
}
