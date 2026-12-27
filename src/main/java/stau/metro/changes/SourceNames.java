package stau.metro.changes;

import com.intellij.openapi.util.io.FileUtilRt;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

/// Which files can have classes and methods to measure, by their names: the rest of what changed is not even read.
public final class SourceNames {

    private SourceNames() {
    }

    /// Whether the name is that of a Java or Kotlin source file.
    public static boolean contains(@NotNull @NonNls String name) {
        return FileUtilRt.extensionEquals(name, "java") || isKotlin(name);
    }

    /// Whether the name is that of a Kotlin source file or script.
    public static boolean isKotlin(@NotNull @NonNls String name) {
        return FileUtilRt.extensionEquals(name, "kt") || FileUtilRt.extensionEquals(name, "kts");
    }
}
