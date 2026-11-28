package stau.metro.i18n;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.PropertyKey;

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
}
