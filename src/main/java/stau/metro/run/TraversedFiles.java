package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.codeInsight.daemon.ProblemHighlightFilter;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.GeneratedSourcesFilter;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.roots.ProjectRootManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.psi.search.SearchScope;
import org.jetbrains.annotations.NotNull;
import stau.metro.settings.StauMetroConfig;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// The single definition of which files the traversals of a metrics run visit. Every method reads the project index
/// or PSI, so they need a read action.
///
/// Generated code is left out unless the settings include it ([StauMetroConfig#isIncludeGeneratedCode], read on
/// each call). [AnalysisScope#accept] already leaves out the files the platform takes for generated sources (those
/// under a generated source root, mostly), so a traversal that should include them lists them apart, with
/// [#generatedFilesLeftOutByTheScope].
public final class TraversedFiles {

    private TraversedFiles() {
    }

    /// Whether the main traversal of a run visits this file, leaving its scope aside: a source file (not compiled,
    /// not binary), in the content of the project and not excluded, accepted by [ProblemHighlightFilter] (so not a
    /// Java file outside the Java source roots, such as one under a resource root), and not generated code
    /// ([GeneratedCode#isGenerated]) unless the settings include it. A file without a virtual file (an in-memory one)
    /// is not traversable.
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
                && ProblemHighlightFilter.shouldProcessFileInBatch(file)
                && (includesGeneratedCode() || !GeneratedCode.isGenerated(file));
    }

    /// The files of the scope under the source roots that the platform takes for generated, which
    /// [AnalysisScope#accept] does not list, when the settings include generated code; none otherwise. A traversal
    /// adds them to the files the scope lists, and may find some of them there too (the scope of a generated
    /// directory lists its files). Only listed: whether each one is traversed is still up to [#isTraversable].
    ///
    /// @param scope the scope of the run
    public static @NotNull List<VirtualFile> generatedFilesLeftOutByTheScope(@NotNull AnalysisScope scope) {
        if (!includesGeneratedCode()) {
            return List.of();
        }
        final Project project = scope.getProject();
        final ProjectFileIndex fileIndex = ProjectFileIndex.getInstance(project);
        final SearchScope searchScope = searchScopeOf(scope);
        final Set<VirtualFile> files = new LinkedHashSet<>();
        for (VirtualFile root : ProjectRootManager.getInstance(project).getContentSourceRoots()) {
            if (!fileIndex.isInGeneratedSources(root)
                    && !GeneratedSourcesFilter.isGeneratedSourceByAnyFilter(root, project)) {
                continue;
            }
            fileIndex.iterateContentUnderDirectory(root, file -> {
                ProgressManager.checkCanceled();
                if (!file.isDirectory() && searchScope.contains(file)) {
                    files.add(file);
                }
                return true;
            });
        }
        return List.copyOf(files);
    }

    private static boolean includesGeneratedCode() {
        return StauMetroConfig.getInstance().isIncludeGeneratedCode();
    }

    /// Whether a run over this scope visits the file that declares the element: the file is in the scope (a generated
    /// source too, when the settings include generated code) and [#isTraversable]. Light elements (a Kotlin light
    /// class) are judged by the file of their navigation element, and one without a file is not traversed.
    ///
    /// @param scope   the scope of the run
    /// @param element the element to ask about; never `null`
    public static boolean isTraversed(@NotNull AnalysisScope scope, @NotNull PsiElement element) {
        final PsiFile file = element.getNavigationElement().getContainingFile();
        if (file == null) {
            return false;
        }
        final VirtualFile virtualFile = file.getVirtualFile();
        return virtualFile != null && isInScope(scope, virtualFile) && isTraversable(file);
    }

    // AnalysisScope#contains leaves out the generated sources once the scope has listed its files (its count, say),
    // so with generated code included they are looked up in the search scope of the scope
    private static boolean isInScope(@NotNull AnalysisScope scope, @NotNull VirtualFile file) {
        return scope.contains(file) || (includesGeneratedCode()
                && GeneratedSourcesFilter.isGeneratedSourceByAnyFilter(file, scope.getProject())
                && searchScopeOf(scope).contains(file));
    }

    // What the scope covers, generated sources included, narrowed by its filter as AnalysisScope#contains does
    private static @NotNull SearchScope searchScopeOf(@NotNull AnalysisScope scope) {
        final SearchScope searchScope = scope.toSearchScope();
        final GlobalSearchScope filter = scope.getFilter();
        return filter == null ? searchScope : searchScope.intersectWith(filter);
    }
}
