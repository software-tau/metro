package stau.metro.core;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiPackage;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

/// The level of the program a metric is calculated at: what kind of element each of its values belongs to.
///
/// The constants are declared from the smallest element to the whole project, and that order is part of the
/// contract: it is the order of the results, of the exports and of the tabs of the results view. Adding or
/// reordering a constant changes all of them.
///
/// Name and element type are plain data, so the enum can be used from any thread and needs no read action.
/// Neither of them is ever null.
public enum MetricLevel {

    /// One value per method.
    METHOD("Method", PsiMethod.class),

    /// One value per concrete or abstract class.
    CLASS("Class", PsiClass.class),

    /// One value per interface. Interfaces are represented by `PsiClass`, like classes.
    INTERFACE("Interface", PsiClass.class),

    /// One value per package.
    PACKAGE("Package", PsiPackage.class),

    /// One value per module.
    MODULE("Module", Module.class),

    /// One value per file type.
    FILE_TYPE("FileType", FileType.class),

    /// One value for the project as a whole.
    PROJECT("Project", Project.class);

    private final @NonNls @NotNull String exportName;
    private final @NotNull Class<?> elementType;

    MetricLevel(@NonNls @NotNull String exportName, @NotNull Class<?> elementType) {
        this.exportName = exportName;
        this.elementType = elementType;
    }

    /// The name the level has in saved files: CSV and XML exports and the stored layout of the results tables.
    /// It is a format, so it never changes and is never translated: `Method`, `Class`, `Interface`, `Package`,
    /// `Module`, `FileType` or `Project`.
    public @NonNls @NotNull String exportName() {
        return exportName;
    }

    /// The type of the elements measured at this level. Interfaces and classes share `PsiClass`.
    public @NotNull Class<?> elementType() {
        return elementType;
    }

    /// Whether a value of this level sums up files of the scope: those of a package, a module or a file type, or all of
    /// them for the project. A run over some of the files only (those changed since a reference) gives such an element
    /// the value of those files, not its own.
    public boolean isAggregate() {
        return this == PACKAGE || this == MODULE || this == FILE_TYPE || this == PROJECT;
    }
}
