package stau.metro.i18n;

import org.jetbrains.annotations.NotNull;
import stau.metro.core.MetricLevel;

/// The names of the metric levels shown in the UI, from [MetroBundle] (so in the plugin language): the long name
/// (for example "Class metrics"), the short one (for example "class") and the plural (for example "classes").
public final class LevelNames {

    private LevelNames() {
    }

    public static String longName(@NotNull MetricLevel level) {
        return switch (level) {
            case CLASS -> MetroBundle.message("ui.level.class-long");
            case INTERFACE -> MetroBundle.message("ui.level.interface-long");
            case METHOD -> MetroBundle.message("ui.level.method-long");
            case MODULE -> MetroBundle.message("ui.level.module-long");
            case PACKAGE -> MetroBundle.message("ui.level.package-long");
            case FILE_TYPE -> MetroBundle.message("ui.level.file-type-long");
            case PROJECT -> MetroBundle.message("ui.level.project-long");
        };
    }

    public static String shortName(@NotNull MetricLevel level) {
        return switch (level) {
            case CLASS -> MetroBundle.message("ui.level.class-short");
            case INTERFACE -> MetroBundle.message("ui.level.interface-short");
            case METHOD -> MetroBundle.message("ui.level.method-short");
            case MODULE -> MetroBundle.message("ui.level.module-short");
            case PACKAGE -> MetroBundle.message("ui.level.package-short");
            case FILE_TYPE -> MetroBundle.message("ui.level.file-type-short");
            case PROJECT -> MetroBundle.message("ui.level.project-short");
        };
    }

    public static String pluralName(@NotNull MetricLevel level) {
        return switch (level) {
            case CLASS -> MetroBundle.message("ui.level.class-plural");
            case INTERFACE -> MetroBundle.message("ui.level.interface-plural");
            case METHOD -> MetroBundle.message("ui.level.method-plural");
            case MODULE -> MetroBundle.message("ui.level.module-plural");
            case PACKAGE -> MetroBundle.message("ui.level.package-plural");
            case FILE_TYPE -> MetroBundle.message("ui.level.file-type-plural");
            case PROJECT -> MetroBundle.message("ui.level.project-plural");
        };
    }
}
