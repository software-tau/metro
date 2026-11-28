package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.codeInsight.daemon.ProblemHighlightFilter;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;

/// The single definition of which files the traversals of a metrics run visit. Both methods read PSI, so they need
/// a read action.
public final class TraversedFiles {

    private TraversedFiles() {
    }

    /// Whether the main traversal of a run visits this file, leaving its scope aside: a source file (not compiled,
    /// not binary), in the content of the project and not excluded, accepted by [ProblemHighlightFilter] (so not a
    /// Java file outside the Java source roots, such as one under a resource root). A file without a virtual file (an
    /// in-memory one) is not traversable.
    ///
    /// @param file the file to ask about; never `null`
    public static boolean isTraversable(@NotNull PsiFile file) {
        if (file instanceof PsiCompiledElement || file.getFileType().isBinary()) {
            return false;
        }
        final VirtualFile virtualFile = file.getVirtualFile();
        if (virtualFile == null) {
            return false;
        }
        final ProjectFileIndex fileIndex = ProjectFileIndex.getInstance(file.getProject());
        return !fileIndex.isExcluded(virtualFile) && fileIndex.isInContent(virtualFile)
                && ProblemHighlightFilter.shouldProcessFileInBatch(file);
    }

    /// Whether a run over this scope visits the file that declares the element: the file is in the scope and
    /// [#isTraversable]. Light elements (a Kotlin light class) are judged by the file of their navigation element,
    /// and one without a file is not traversed.
    ///
    /// @param scope   the scope of the run
    /// @param element the element to ask about; never `null`
    public static boolean isTraversed(@NotNull AnalysisScope scope, @NotNull PsiElement element) {
        final PsiFile file = element.getNavigationElement().getContainingFile();
        if (file == null) {
            return false;
        }
        final VirtualFile virtualFile = file.getVirtualFile();
        return virtualFile != null && scope.contains(virtualFile) && isTraversable(file);
    }
}
