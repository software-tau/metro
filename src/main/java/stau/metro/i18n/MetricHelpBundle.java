package stau.metro.i18n;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;

import java.util.ResourceBundle;

/**
 * Texts of the metrics help: concepts, aspects, profiles, types and help labels.
 */
public final class MetricHelpBundle extends StauBundle {

    public static final String BUNDLE = "messages.MetricHelpBundle";
    private static final MetricHelpBundle INSTANCE = new MetricHelpBundle();

    private MetricHelpBundle() {
        super(MetricHelpBundle.class, BUNDLE);
    }

    public static @NotNull @Nls String message(@NotNull @PropertyKey(resourceBundle = BUNDLE) String key,
                                               Object... params) {
        return INSTANCE.getMessage(key, params);
    }

    /**
     * For keys built at runtime, such as {@code "concept." + id + ".summary"}. The text is returned verbatim: unlike
     * {@link #message}, an {@code &} is not taken as a mnemonic marker.
     *
     * @return the message, or null if the key does not exist
     */
    public static @Nullable @Nls String find(@NotNull @NonNls String key) {
        final ResourceBundle bundle = INSTANCE.currentBundle();
        return bundle.containsKey(key) ? bundle.getString(key) : null;
    }
}
