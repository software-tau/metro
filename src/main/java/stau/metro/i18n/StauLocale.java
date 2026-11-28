package stau.metro.i18n;

import com.intellij.DynamicBundle;
import com.intellij.openapi.application.ApplicationManager;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.settings.StauMetroConfig;

import java.util.Locale;
import java.util.function.Supplier;

/**
 * Resolves the locale of every {@link StauBundle}: the language chosen in the plugin settings, which may differ from
 * the IDE language.
 */
public final class StauLocale {

    public static final Locale SPANISH = Locale.of("es");

    private static volatile @Nullable Locale override;

    private StauLocale() {
    }

    public static @NotNull Locale current() {
        final Locale forced = override;
        if (forced != null) {
            return forced;
        }
        if (ApplicationManager.getApplication() == null) {
            return Locale.ENGLISH;
        }
        return resolve(StauMetroConfig.getInstance().getLanguage(), DynamicBundle.getLocale());
    }

    static @NotNull Locale resolve(@NotNull PluginLanguage language, @NotNull Locale ideLocale) {
        return switch (language) {
            case EN -> Locale.ENGLISH;
            case ES -> SPANISH;
            case AUTO -> SPANISH.getLanguage().equals(ideLocale.getLanguage()) ? SPANISH : Locale.ENGLISH;
        };
    }

    /**
     * Runs {@code action} with every {@link StauBundle} resolved in {@code locale}, without touching the user settings.
     * Used by tests and by the documentation generator.
     */
    public static <T> T withOverride(@NotNull Locale locale, @NotNull Supplier<T> action) {
        final Locale previous = override;
        override = locale;
        try {
            return action.get();
        } finally {
            override = previous;
        }
    }
}
