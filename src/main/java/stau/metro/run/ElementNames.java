package stau.metro.run;

import com.intellij.openapi.fileTypes.FileType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;

/// The text a measured element is shown with, in the language of the plugin: the key it is filed under, except for the
/// project ("Project") and a file type (its description). Shared by the results tables and the HTML export.
public final class ElementNames {

    private ElementNames() {
    }

    /// @param results  the values of the level the element belongs to
    /// @param snapshot the values of the same level in the snapshot compared with, or `null`; it names an element that
    ///                 the results no longer have
    /// @param key      the key of the element in the results
    public static @NotNull String of(@NotNull MetricLevel level, @NotNull MetricsResult results,
                                     @Nullable MetricsResult snapshot, @NotNull String key) {
        if (level == MetricLevel.PROJECT) {
            return MetroBundle.message("ui.element.project");
        }
        Object original = results.getOriginalForMeasuredObject(key);
        if (original == null && snapshot != null) {
            original = snapshot.getOriginalForMeasuredObject(key);
        }
        return original instanceof FileType fileType ? fileType.getDescription() : key;
    }
}
