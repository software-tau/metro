package stau.metro.ui;

import com.intellij.openapi.util.text.StringUtil;
import org.jetbrains.annotations.NotNull;

import java.util.function.Predicate;

/// The extension that the native save panel of macOS adds to the name typed. The panel adds the first extension of
/// the filter of the dialog to a name that does not end in it, so `report.sarif` comes back as `report.sarif.csv`
/// and `cc.svg` as `cc.svg.png`, which would be written in the format of the added extension without a word.
public final class AddedExtension {

    private AddedExtension() {
    }

    /// @param fileName   the name the save dialog returned
    /// @param added      the first extension of its filter, without the dot
    /// @param isSupported whether a name ends in one of the extensions the export knows
    /// @return the name without the extension the panel added, when what remains ends in a supported extension;
    ///         otherwise the name as it is
    public static @NotNull String strip(@NotNull String fileName, @NotNull String added,
                                        @NotNull Predicate<String> isSupported) {
        final String suffix = '.' + added;
        if (StringUtil.endsWithIgnoreCase(fileName, suffix)) {
            final String typed = fileName.substring(0, fileName.length() - suffix.length());
            if (isSupported.test(typed)) {
                return typed;
            }
        }
        return fileName;
    }
}
