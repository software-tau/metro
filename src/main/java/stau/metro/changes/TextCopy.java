package stau.metro.changes;

import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.project.Project;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiFileFactory;
import com.intellij.psi.impl.source.PsiFileImpl;
import com.intellij.util.LocalTimeCounter;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// The code of a version of a file that is not in the project, parsed in memory: nothing is written, and the project does
/// not know of it. The metrics that depend on the text alone have for it the values that they would have for a file
/// with that text (`TextCopyTest`); [ComparableMetrics] tells which ones.
final class TextCopy {

    private TextCopy() {
    }

    /// Inside a read action.
    ///
    /// @param name     the name of the file, which gives its language
    /// @param text     its content, with `\n` between its lines
    /// @param original the file of the project that it is a version of: its module, and what the project accepted of its
    ///                 elements, are those of the copy; `null` if it is no longer there
    static @NotNull PsiFile of(@NotNull Project project, @NotNull @NonNls String name, @NotNull String text,
                               @Nullable PsiFile original) {
        final FileType type = FileTypeManager.getInstance().getFileTypeByFileName(name);
        // physical, as some metrics leave out the elements that are not, such as the generated ones
        final PsiFile copy = PsiFileFactory.getInstance(project)
                .createFileFromText(name, type, text, LocalTimeCounter.currentTime(), true, false);
        if (original != null && copy instanceof PsiFileImpl file) {
            file.setOriginalFile(original);
        }
        return copy;
    }
}
