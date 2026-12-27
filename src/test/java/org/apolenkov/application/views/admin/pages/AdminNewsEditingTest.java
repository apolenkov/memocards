package org.apolenkov.application.views.admin.pages;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.vaadin.flow.component.dialog.Dialog;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;
import com.vaadin.flow.router.AfterNavigationEvent;
import java.time.LocalDateTime;
import java.util.List;
import org.apolenkov.application.config.ui.UIConfig;
import org.apolenkov.application.domain.usecase.NewsUseCase;
import org.apolenkov.application.model.News;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.admin.constants.AdminConstants;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("Editing the news")
class AdminNewsEditingTest {

    private static final News ARTICLE =
            new News(3L, "Release notes", "Body", "Ann", LocalDateTime.of(2026, 1, 1, 12, 0));

    private final NewsUseCase newsUseCase = mock(NewsUseCase.class);

    private TestUi screen;
    private AdminNewsView view;

    @BeforeEach
    void setUp() {
        screen = new TestUi();
        SecurityContextHolder.getContext()
                .setAuthentication(new TestingAuthenticationToken("editor@example.com", "", "ROLE_ADMIN"));
        when(newsUseCase.getAllNews()).thenReturn(List.of(ARTICLE));
        view = new AdminNewsView(newsUseCase, new UIConfig(new UIConfig.Search(300), new UIConfig.Pagination(20)));
        ReflectionTestUtils.invokeMethod(view, "init");
        screen.show(view);
        view.afterNavigation(mock(AfterNavigationEvent.class));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        screen.close();
    }

    @Test
    @DisplayName("A new article is signed by the editor, saved trimmed and confirmed")
    void createsArticle() {
        final Dialog dialog = open(AdminConstants.ADMIN_NEWS_ADD_KEY);
        assertThat(titleOf(dialog)).isEqualTo(screen.text(AdminConstants.ADMIN_NEWS_ADD_KEY));
        title(dialog).setValue(" Weekly digest ");
        content(dialog).setValue(" What is new ");

        screen.click(dialog, AdminConstants.DIALOG_SAVE_KEY);

        verify(newsUseCase).createNews("Weekly digest", "What is new", "editor@example.com");
        assertThat(dialog.isOpened()).isFalse();
        assertThat(screen.notifications()).containsExactly(screen.text(AdminConstants.ADMIN_NEWS_CREATED_KEY));
    }

    @Test
    @DisplayName("An article without a title or a text is not saved")
    void refusesIncompleteArticle() {
        final Dialog dialog = open(AdminConstants.ADMIN_NEWS_ADD_KEY);

        screen.click(dialog, AdminConstants.DIALOG_SAVE_KEY);
        assertThat(title(dialog).isInvalid()).isTrue();

        title(dialog).setValue("Weekly digest");
        screen.click(dialog, AdminConstants.DIALOG_SAVE_KEY);
        assertThat(content(dialog).isInvalid()).isTrue();

        assertThat(dialog.isOpened()).isTrue();
        verify(newsUseCase, never()).createNews(any(), any(), any());

        screen.click(dialog, AdminConstants.COMMON_CANCEL_KEY);
        assertThat(dialog.isOpened()).isFalse();
    }

    @Test
    @DisplayName("The edit dialog starts from the article and saves the changes to it")
    void updatesArticle() {
        final Dialog dialog = open(AdminConstants.COMMON_EDIT_KEY);
        assertThat(titleOf(dialog)).isEqualTo(screen.text(AdminConstants.DIALOG_EDIT_KEY));
        assertThat(title(dialog).getValue()).isEqualTo("Release notes");
        assertThat(content(dialog).getValue()).isEqualTo("Body");
        title(dialog).setValue("Release 2");

        screen.click(dialog, AdminConstants.DIALOG_SAVE_KEY);

        verify(newsUseCase).updateNews(3L, "Release 2", "Body", "Ann");
        assertThat(screen.notifications()).containsExactly(screen.text(AdminConstants.ADMIN_NEWS_UPDATED_KEY));
    }

    @Test
    @DisplayName("An article is deleted after the confirmation, and the list is loaded again")
    void deletesArticle() {
        final Dialog dialog = open(AdminConstants.COMMON_DELETE_KEY);
        verify(newsUseCase, never()).deleteNews(anyLong());
        when(newsUseCase.getAllNews()).thenReturn(List.of());

        screen.click(dialog, AdminConstants.DIALOG_CONFIRM_KEY);

        verify(newsUseCase).deleteNews(3L);
        assertThat(ComponentTree.findAll(view, H3.class)).isEmpty();
        assertThat(screen.notifications()).containsExactly(screen.text(AdminConstants.ADMIN_NEWS_DELETED_KEY));
    }

    @Test
    @DisplayName("Every failure is shown with its reason")
    void showsFailures() {
        final RuntimeException failure = new IllegalStateException("No connection");
        doThrow(failure).when(newsUseCase).createNews(any(), any(), any());
        doThrow(failure).when(newsUseCase).updateNews(anyLong(), any(), any(), any());
        doThrow(failure).when(newsUseCase).deleteNews(anyLong());

        final Dialog create = open(AdminConstants.ADMIN_NEWS_ADD_KEY);
        title(create).setValue("Weekly digest");
        content(create).setValue("What is new");
        screen.click(create, AdminConstants.DIALOG_SAVE_KEY);
        screen.click(open(AdminConstants.COMMON_EDIT_KEY), AdminConstants.DIALOG_SAVE_KEY);
        screen.click(open(AdminConstants.COMMON_DELETE_KEY), AdminConstants.DIALOG_CONFIRM_KEY);

        verify(newsUseCase).createNews("Weekly digest", "What is new", "editor@example.com");
        verify(newsUseCase).updateNews(3L, "Release notes", "Body", "Ann");
        verify(newsUseCase).deleteNews(3L);
        assertThat(screen.notifications())
                .containsExactly(
                        screen.text(AdminConstants.ADMIN_NEWS_ERROR_CREATE_KEY, "No connection"),
                        screen.text(AdminConstants.ADMIN_NEWS_ERROR_UPDATE_KEY, "No connection"),
                        screen.text(AdminConstants.ADMIN_NEWS_ERROR_DELETE_KEY, "No connection"));
    }

    @Test
    @DisplayName("A screen that was left no longer opens the dialog")
    void leavingRemovesListeners() {
        screen.hide(view);

        screen.click(view, AdminConstants.ADMIN_NEWS_ADD_KEY);

        assertThat(screen.all(Dialog.class)).isEmpty();
    }

    private Dialog open(final String button) {
        screen.click(view, button);
        final List<Dialog> opened = screen.all(Dialog.class).stream()
                .filter(Dialog::isOpened)
                .toList();
        assertThat(opened).hasSize(1);
        return opened.getFirst();
    }

    private static String titleOf(final Dialog dialog) {
        return ComponentTree.findAll(dialog, H3.class).getFirst().getText();
    }

    private static TextField title(final Dialog dialog) {
        return ComponentTree.findAll(dialog, TextField.class).getFirst();
    }

    private static TextArea content(final Dialog dialog) {
        return ComponentTree.findAll(dialog, TextArea.class).getFirst();
    }
}
