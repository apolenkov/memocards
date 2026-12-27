package org.apolenkov.application.views.admin.components;

import static org.assertj.core.api.Assertions.assertThat;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.html.Span;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.apolenkov.application.model.News;
import org.apolenkov.application.testsupport.ComponentTree;
import org.apolenkov.application.testsupport.TestUi;
import org.apolenkov.application.views.admin.constants.AdminConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

@DisplayName("News deletion confirmation")
class AdminNewsDeleteDialogTest {

    private final AtomicInteger confirmed = new AtomicInteger();
    private final News news = new News(1L, "Release 2.0", "Notes", "Admin", LocalDateTime.now());

    @Test
    @DisplayName("The message names the article that is being deleted")
    void messageNamesTheArticle() {
        final AdminNewsDeleteDialog dialog = buildDialog();

        assertThat(ComponentTree.findAll(dialog, Span.class))
                .filteredOn(span -> span.hasClassName(AdminConstants.ADMIN_DIALOG_CONFIRM_TITLE_CLASS))
                .extracting(Span::getText)
                .containsExactly("Release 2.0");
    }

    @Test
    @DisplayName("Only the confirm button runs the deletion callback")
    void onlyConfirmRunsCallback() {
        try (TestUi screen = new TestUi()) {
            final AdminNewsDeleteDialog dialog = screen.show(
                    new AdminNewsDeleteDialog(news, () -> confirmed.incrementAndGet() > 0, () -> {}, () -> {}));
            dialog.open();
            final List<Button> buttons = ComponentTree.findAll(dialog, Button.class);

            ComponentTree.click(buttons.get(1));
            assertThat(dialog.isOpened()).isFalse();
            ComponentTree.click(buttons.getFirst());
            assertThat(confirmed).hasValue(0);

            final AdminNewsDeleteDialog retry = screen.show(
                    new AdminNewsDeleteDialog(news, () -> confirmed.incrementAndGet() > 0, () -> {}, () -> {}));
            retry.open();
            final Button confirm = ComponentTree.findAll(retry, Button.class).getFirst();
            ComponentTree.click(confirm);
            ComponentTree.click(confirm);
            assertThat(confirmed).hasValue(1);
            assertThat(retry.isOpened()).isFalse();
        }
    }

    private AdminNewsDeleteDialog buildDialog() {
        final AdminNewsDeleteDialog dialog =
                new AdminNewsDeleteDialog(news, () -> confirmed.incrementAndGet() > 0, () -> {}, () -> {});
        ReflectionTestUtils.invokeMethod(dialog, "build");
        return dialog;
    }
}
