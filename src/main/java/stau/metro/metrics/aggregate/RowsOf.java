package stau.metro.metrics.aggregate;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.module.Module;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiPackage;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.Metric;
import stau.metro.metrics.psi.ElementLocation;

import java.util.Collection;
import java.util.List;

/// The rows of a metric that adds up: what a value is posted for. They depend on the level of the metric and on
/// whether it is recursive: a package, a package and its ancestors, a module, the file type of the element's file or,
/// for the project, the project of the element.
/// Any other level has no rows and is rejected with an [IllegalArgumentException].
///
/// The methods read PSI, so they run inside a read action.
final class RowsOf {

    private RowsOf() {
    }

    /// The rows that an element belongs to; empty when it has none. Never creates a row by itself.
    static @NotNull Collection<?> of(@NotNull Metric metric, @NotNull PsiElement element) {
        return switch (metric.getLevel()) {
            case PACKAGE -> metric.isRecursive()
                    ? List.of(ElementLocation.packageAndParentsOf(element))
                    : packageOf(element);
            case MODULE -> {
                final Module module = ElementLocation.moduleOf(element);
                yield module == null ? List.of() : List.of(module);
            }
            case FILE_TYPE -> {
                final FileType fileType = ElementLocation.fileTypeOf(element);
                yield fileType == null ? List.of() : List.of(fileType);
            }
            case PROJECT -> List.of(element.getProject());
            default -> throw unsupported(metric);
        };
    }

    private static List<PsiPackage> packageOf(PsiElement element) {
        final PsiPackage aPackage = ElementLocation.packageOf(element);
        return aPackage == null ? List.of() : List.of(aPackage);
    }

    private static IllegalArgumentException unsupported(Metric metric) {
        return new IllegalArgumentException(
                "Only package, module, file type and project metrics add up by rows: " + metric.getId() + " is "
                        + metric.getLevel());
    }
}
