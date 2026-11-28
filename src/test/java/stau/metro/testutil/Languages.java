package stau.metro.testutil;

import stau.metro.i18n.StauLocale;

import java.util.Locale;
import java.util.function.Supplier;

/// Runs code with the plugin language overridden, so that a test asserts on the texts of one language whatever the
/// settings say. A block lambda that returns nothing takes the [Runnable] variant, one that returns a value the
/// [Supplier] one.
public final class Languages {

    private Languages() {
    }

    public static <T> T english(Supplier<T> action) {
        return StauLocale.withOverride(Locale.ENGLISH, action);
    }

    public static void english(Runnable action) {
        english(() -> {
            action.run();
            return null;
        });
    }

    public static <T> T spanish(Supplier<T> action) {
        return StauLocale.withOverride(StauLocale.SPANISH, action);
    }

    public static void spanish(Runnable action) {
        spanish(() -> {
            action.run();
            return null;
        });
    }
}
