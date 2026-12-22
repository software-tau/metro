package stau.metro.editor;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.run.RowKeys;
import stau.metro.run.RowOrigin;
import stau.metro.thresholds.Limit;

import java.util.List;

/// The accepted hot spots of the project ([Acceptances]) as they apply to the elements of one file, for one pass of
/// the hints or of the inspection. Used in the thread of the pass, inside its read action.
///
/// An acceptance is of an element when it has the key of its row ([FileValues#keyOf]), as it is or with a qualifier
/// that its file can get ([RowKeys#possibleKeys]): the file alone does not tell whether another module has an element
/// of that name, and looking for it in each pass would cost a search of the project. So one accepted under the plain
/// key, before another module had an element of that name, applies here to both.
final class EditorAcceptances {

    private final PsiFile file;
    private final Acceptances acceptances;
    // where the file is, for the qualified keys; read once, for the first value that asks
    private boolean originKnown = false;
    private @Nullable RowOrigin origin = null;

    private EditorAcceptances(@NotNull PsiFile file, @NotNull Acceptances acceptances) {
        this.file = file;
        this.acceptances = acceptances;
    }

    /// The acceptances of the project of the file.
    ///
    /// The platform reads them from disk for the first who asks. A pass over an editor does not wait for that inside
    /// its read action: it has none until they are read, in another thread, and then the open files are highlighted
    /// again ([BaselineRefresh#readLater]). Whoever has no second pass waits.
    ///
    /// @param mayWait whether to wait for the file of the acceptances if it was not read yet
    static @NotNull EditorAcceptances of(@NotNull PsiFile file, boolean mayWait) {
        final Project project = file.getProject();
        if (!mayWait && ProjectBaseline.isAvailable(project) && !ProjectBaseline.isRead(project)) {
            BaselineRefresh.readLater(project);
            return of(file, Acceptances.NONE);
        }
        return of(file, ProjectBaseline.acceptancesOf(project));
    }

    /// The acceptances given, for the file.
    static @NotNull EditorAcceptances of(@NotNull PsiFile file, @NotNull Acceptances acceptances) {
        return new EditorAcceptances(file, acceptances);
    }

    /// The acceptance of the metric of an element of the file: one that covers its value, beyond the limit it crosses,
    /// or else one that the value is worse than; `null` if it is not accepted at any value.
    @Nullable Acceptance find(@NotNull Metric metric, @NotNull PsiElement element, double value,
                              @NotNull Limit crossed) {
        if (acceptances.isEmpty()) {
            return null;
        }
        final String plain = FileValues.of(file).keyOf(metric.getLevel(), element);
        if (plain == null) {
            return null;
        }
        Acceptance found = null;
        for (final String key : possibleKeys(plain)) {
            final Acceptance acceptance = acceptances.get(metric, key);
            if (acceptance != null) {
                if (Acceptances.covers(acceptance, value, crossed)) {
                    return acceptance;
                }
                found = found == null ? acceptance : found;
            }
        }
        return found;
    }

    /// Whether an acceptance covers the value of the metric for an element of the file, beyond the limit it crosses.
    boolean covers(@NotNull Metric metric, @NotNull PsiElement element, double value, @NotNull Limit crossed) {
        final Acceptance acceptance = find(metric, element, value, crossed);
        return acceptance != null && Acceptances.covers(acceptance, value, crossed);
    }

    private List<String> possibleKeys(String plain) {
        if (!originKnown) {
            final VirtualFile virtualFile = file.getOriginalFile().getVirtualFile();
            origin = virtualFile == null ? null : RowOrigin.of(file.getProject(), virtualFile);
            originKnown = true;
        }
        return RowKeys.possibleKeys(plain, origin);
    }
}
