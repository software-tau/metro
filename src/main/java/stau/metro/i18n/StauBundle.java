package stau.metro.i18n;

import com.intellij.AbstractBundle;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.ResourceBundle;

/**
 * Base class of the plugin message bundles. Unlike {@link com.intellij.DynamicBundle}, it resolves messages in the
 * language chosen in the plugin settings ({@link StauLocale}) instead of the IDE language. The base {@code .properties}
 * file is English; translations live in {@code _<language>.properties} files.
 * <p>
 * Every message is looked up in the current language. {@link ResourceBundle} caches one bundle per locale, so a
 * language switch takes effect at once, with no cache to clear.
 */
public abstract class StauBundle extends AbstractBundle {

    // Without this, ResourceBundle falls back to the JVM default locale: choosing English on a Spanish system would
    // show Spanish.
    private static final ResourceBundle.Control NO_JVM_LOCALE_FALLBACK =
            ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES);

    private final @NonNls String pathToBundle;
    private final ClassLoader classLoader;

    protected StauBundle(@NotNull Class<?> bundleClass, @NotNull @NonNls String pathToBundle) {
        super(bundleClass, pathToBundle);
        this.pathToBundle = pathToBundle;
        classLoader = bundleClass.getClassLoader();
    }

    @Override
    public @NotNull @Nls String getMessage(@NotNull String key, @NotNull Object... params) {
        return AbstractBundle.message(currentBundle(), key, params);
    }

    /**
     * @return the messages in the current {@link StauLocale}
     */
    protected final @NotNull ResourceBundle currentBundle() {
        return bundle(StauLocale.current());
    }

    /**
     * @return the messages in the given language, whatever the language of the plugin
     */
    protected final @NotNull ResourceBundle bundle(@NotNull Locale locale) {
        return ResourceBundle.getBundle(pathToBundle, locale, classLoader, NO_JVM_LOCALE_FALLBACK);
    }
}
