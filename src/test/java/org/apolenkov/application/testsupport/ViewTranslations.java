package org.apolenkov.application.testsupport;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

import com.vaadin.flow.internal.LocaleUtil;
import java.util.Locale;
import java.util.Optional;
import org.apolenkov.application.config.vaadin.AppI18NProvider;
import org.mockito.MockedStatic;

/** Supplies application translations without starting a Vaadin servlet. */
public final class ViewTranslations implements AutoCloseable {

    private final MockedStatic<LocaleUtil> translations = mockStatic(LocaleUtil.class);

    /** Uses the English application bundle on the current test thread. */
    public ViewTranslations() {
        translations.when(LocaleUtil::getI18NProvider).thenReturn(Optional.of(new AppI18NProvider()));
        translations.when(() -> LocaleUtil.getLocale(any())).thenReturn(Locale.ENGLISH);
        translations.when(LocaleUtil::getLocale).thenReturn(Locale.ENGLISH);
    }

    @Override
    public void close() {
        translations.close();
    }
}
