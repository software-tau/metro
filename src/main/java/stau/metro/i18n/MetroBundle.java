package stau.metro.i18n;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.PropertyKey;
import java.util.function.Supplier;

public final class MetroBundle extends StauBundle {

    public static final String BUNDLE = "messages.MetroBundle";
    private static final MetroBundle INSTANCE = new MetroBundle();

    private MetroBundle() {
        super(MetroBundle.class, BUNDLE);
    }

    @SuppressWarnings("OverloadedVarargsMethod")
    @NotNull
    @Nls
    public static String message(@NotNull @PropertyKey(resourceBundle = BUNDLE) String key, Object... params) {
        return INSTANCE.getMessage(key, params);
    }

    /// A supplier that looks the message up each time it is called, so that it follows the plugin language.
    @NotNull
    public static Supplier<String> messagePointer(@NotNull @PropertyKey(resourceBundle = BUNDLE) String key, Object... params) {
        return () -> INSTANCE.getMessage(key, params);
    }
}
