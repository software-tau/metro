package stau.metro.i18n;

import com.intellij.AbstractBundle;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;

import java.util.Locale;
import java.util.ResourceBundle;

public final class MetricNamesBundle extends StauBundle {

    public static final String BUNDLE = "messages.MetricNamesBundle";
    private static final MetricNamesBundle INSTANCE = new MetricNamesBundle();

    private MetricNamesBundle() {
        super(MetricNamesBundle.class, BUNDLE);
    }

    @NotNull
    public static String message(@PropertyKey(resourceBundle = BUNDLE) String key, Object... params) {
        return INSTANCE.getMessage(key, params);
    }

    /// The message in English, whatever the language of the plugin, for files that must not depend on it; `null` for a
    /// key the bundle does not have, such as the name of a metric that another plugin contributes.
    public static @Nullable @NonNls String english(@NotNull @NonNls String key) {
        final ResourceBundle bundle = INSTANCE.bundle(Locale.ENGLISH);
        return bundle.containsKey(key) ? AbstractBundle.message(bundle, key) : null;
    }
}
