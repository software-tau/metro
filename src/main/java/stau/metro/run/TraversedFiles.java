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
import com.intellij.psi.PsiElementVisitor;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.search.SearchScope;
import com.intellij.util.Processor;
import com.intellij.util.containers.ContainerUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.LanguageSupport;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.RunSettings;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/// The single definition of which files the traversals of a metrics run visit. Every method reads the project index
/// or PSI, so they need a read action.
///
/// Generated code is left out unless the settings include it ([RunSettings#includeGeneratedCode]: those the project
/// shares, or else those of the IDE, read on each call with [RunSettings#effective]). [AnalysisScope#accept] already
/// leaves out the files the platform takes for generated sources (those under a generated source root, mostly), so a
/// traversal that should include them lists them apart, with [#generatedFilesLeftOutByTheScope].
///
/// [AnalysisScope#accept] also leaves out the files that the IDE does not analyse in batch ([ProblemHighlightFilter]);
/// a language support may still measure some of them ([LanguageSupport#measuresUnanalysed]: a Kotlin script without
/// a script configuration, when the settings measure scripts), which [#list] adds
/// ([LanguageSupport#unanalysedFiles]).
///
/// The code that the project does not measure ([ExcludedCode]) is left out too, wherever a file comes from;
/// [#countExcluded] tells how much of a scope that is.
public final class TraversedFiles {

    private TraversedFiles() {
    }

    /// The files that a run over the scope visits: those of the scope that [#isTraversable] accepts, plus the generated
    /// sources that [#generatedFilesLeftOutByTheScope] adds and the files that the language supports measure although
    /// the IDE does not analyse them ([LanguageSupport#unanalysedFiles]), if [#isTraversable] accepts them, each once
    /// and in the order of the scope. It traverses the scope, which commits the documents and parses each file, so a
    /// run calls it once and shares the list. The files are only listed, not processed: the platform visits each file
    /// in a read action that it cancels and starts again when a write action comes, so a pass that had processed the
    /// file would see it twice. It takes its own read actions, so it must not be called inside one, and it checks for
    /// cancellation at each file.
    ///
    /// @param scope the scope of the run
    public static @NotNull List<VirtualFile> list(@NotNull AnalysisScope scope) {
        final Set<VirtualFile> files = new LinkedHashSet<>();
        scope.accept(new PsiElementVisitor() {
            @Override
            public void visitFile(@NotNull PsiFile file) {
                super.visitFile(file);
                ProgressManager.checkCanceled();
                if (isTraversable(file)) {
                    files.add(file.getVirtualFile());
                }
            }
        });
        final Project project = scope.getProject();
        for (VirtualFile generated : SmartReadAction.compute(project, () -> generatedFilesLeftOutByTheScope(scope))) {
            ProgressManager.checkCanceled();
            if (!files.contains(generated) && SmartReadAction.compute(project, () -> isTraversableFile(project, generated))) {
                files.add(generated);
            }
        }
        for (VirtualFile unanalysed : SmartReadAction.compute(project, () -> unanalysedFiles(scope))) {
            ProgressManager.checkCanceled();
            if (!files.contains(unanalysed)
                    && SmartReadAction.compute(project, () -> isTraversableFile(project, unanalysed))) {
                files.add(unanalysed);
            }
        }
        return new ArrayList<>(files);
    }

    /// Whether a run over the scope would measure some file: one that [#list] would have and that is a source file
    /// ([#isSource]). It stops at the first one, so it costs little for a scope that has some, however large. As
    /// [#list], it takes its own read actions, so it must not be called inside one, and it checks for cancellation at
    /// each file.
    ///
    /// @param scope the scope of the run
    public static boolean hasSource(@NotNull AnalysisScope scope) {
        final Project project = scope.getProject();
        // the traversals of the platform go on while their processor returns true
        final Processor<VirtualFile> untilSource = file -> {
            ProgressManager.checkCanceled();
            return file.isDirectory() || !SmartReadAction.compute(project, () -> isSourceToTraverse(project, file));
        };
        return !scope.accept(untilSource)
                || !ContainerUtil.process(SmartReadAction.compute(project,
                        () -> generatedFilesLeftOutByTheScope(scope)), untilSource)
                || !ContainerUtil.process(SmartReadAction.compute(project, () -> unanalysedFiles(scope)), untilSource);
    }

    private static boolean isSourceToTraverse(@NotNull Project project, @NotNull VirtualFile virtualFile) {
        final PsiFile file = virtualFile.isValid() ? PsiManager.getInstance(project).findFile(virtualFile) : null;
        return file != null && isSource(file) && isTraversable(file);
    }

    /// How many source files ([#isSource]) a run over the scope leaves out only because they are of the code that the
    /// project does not measure ([ExcludedCode]): without the list, [#list] would have them. As [#list], it takes its
    /// own read actions, so it must not be called inside one, and it checks for cancellation at each file. Only the
    /// files that the list covers are looked at, so it costs little for a project without one.
    ///
    /// @param scope the scope of the run
    public static int countExcluded(@NotNull AnalysisScope scope) {
        final Project project = scope.getProject();
        if (ExcludedCode.of(project).isEmpty()) {
            return 0;
        }
        final Set<VirtualFile> files = new HashSet<>();
        final Processor<VirtualFile> count = file -> {
            ProgressManager.checkCanceled();
            if (!file.isDirectory() && ExcludedCode.contains(project, file)
                    && SmartReadAction.compute(project, () -> isExcludedSource(project, file))) {
                files.add(file);
            }
            return true;
        };
        scope.accept(count);
        SmartReadAction.compute(project, () -> generatedFilesLeftOutByTheScope(scope)).forEach(count::process);
        SmartReadAction.compute(project, () -> unanalysedFiles(scope)).forEach(count::process);
        return files.size();
    }

    // Of a file that the list covers: whether it would be measured without it
    private static boolean isExcludedSource(@NotNull Project project, @NotNull VirtualFile virtualFile) {
        final PsiFile file = virtualFile.isValid() ? PsiManager.getInstance(project).findFile(virtualFile) : null;
        return file != null && isSource(file) && isMeasurable(file);
    }

    /// Whether the file is of a language that the metrics of methods and classes measure: Java, or one that a language
    /// support handles. A run that visited none has no results ([MetricsRun#hasResults]).
    static boolean isSource(@NotNull PsiFile file) {
        return file instanceof PsiJavaFile || LanguageSupport.forFile(file) != null;
    }

    // The files of the scope that a language support measures although the IDE does not analyse them
    private static List<VirtualFile> unanalysedFiles(AnalysisScope scope) {
        final Set<VirtualFile> files = new LinkedHashSet<>();
        final SearchScope searchScope = searchScopeOf(scope);
        for (LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            files.addAll(support.unanalysedFiles(scope.getProject(), searchScope));
        }
        return List.copyOf(files);
    }

    private static boolean isTraversableFile(@NotNull Project project, @NotNull VirtualFile virtualFile) {
        final PsiFile file = virtualFile.isValid() ? PsiManager.getInstance(project).findFile(virtualFile) : null;
        return file != null && isTraversable(file);
    }

    /// Whether the main traversal of a run visits this file, leaving its scope aside: a source file (not compiled,
    /// not binary), in the content of the project and not excluded, accepted by [ProblemHighlightFilter] (so not a
    /// Java file outside the Java source roots, such as one under a resource root) or measured by a language support
    /// although the IDE does not analyse it ([LanguageSupport#measuresUnanalysed]), and not generated code
    /// ([GeneratedCode#isGenerated]) unless the settings include it, nor of the code that the project does not measure
    /// ([ExcludedCode]). A file without a virtual file (an in-memory one) is not traversable.
    ///
    /// @param file the file to ask about; never `null`
    public static boolean isTraversable(@NotNull PsiFile file) {
        final VirtualFile virtualFile = file.getVirtualFile();
        return virtualFile != null && !ExcludedCode.contains(file.getProject(), virtualFile) && isMeasurable(file);
    }

    // As isTraversable, for a project that measures all its code
    private static boolean isMeasurable(@NotNull PsiFile file) {
        if (file instanceof PsiCompiledElement || file.getFileType().isBinary()) {
            return false;
        }
        final VirtualFile virtualFile = file.getVirtualFile();
        if (virtualFile == null) {
            return false;
        }
        final ProjectFileIndex fileIndex = ProjectFileIndex.getInstance(file.getProject());
        return !fileIndex.isExcluded(virtualFile) && fileIndex.isInContent(virtualFile)
                && (ProblemHighlightFilter.shouldProcessFileInBatch(file) || isMeasuredUnanalysed(file))
                && (includesGeneratedCode(file.getProject()) || !GeneratedCode.isGenerated(file));
    }

    private static boolean isMeasuredUnanalysed(PsiFile file) {
        for (LanguageSupport support : LanguageSupport.EXTENSION_POINT_NAME.getExtensionList()) {
            if (support.measuresUnanalysed(file)) {
                return true;
            }
        }
        return false;
    }

    /// The files of the scope under the source roots that the platform takes for generated, which
    /// [AnalysisScope#accept] does not list, when the settings include generated code; none otherwise. A traversal
    /// adds them to the files the scope lists, and may find some of them there too (the scope of a generated
    /// directory lists its files). Only listed: whether each one is traversed is still up to [#isTraversable].
    ///
    /// @param scope the scope of the run
    public static @NotNull List<VirtualFile> generatedFilesLeftOutByTheScope(@NotNull AnalysisScope scope) {
        final Project project = scope.getProject();
        if (!includesGeneratedCode(project)) {
            return List.of();
        }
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

    private static boolean includesGeneratedCode(@NotNull Project project) {
        return RunSettings.effective(project).includeGeneratedCode();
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

    /// Whether the file is of the scope, a generated source too when the settings include generated code.
    /// [AnalysisScope#contains] leaves those out once the scope has listed its files (its count, say), so they are
    /// looked up in the search scope of the scope. A module and a directory list their files the first time they are
    /// asked.
    public static boolean isInScope(@NotNull AnalysisScope scope, @NotNull VirtualFile file) {
        return scope.contains(file) || (includesGeneratedCode(scope.getProject())
                && GeneratedSourcesFilter.isGeneratedSourceByAnyFilter(file, scope.getProject())
                && searchScopeOf(scope).contains(file));
    }

    // What the scope covers, generated sources included. The filter that AnalysisScope#contains also applies is left
    // out: reading it is internal API, and no scope of a run has one (only the platform's Run Inspection by Name sets it)
    private static @NotNull SearchScope searchScopeOf(@NotNull AnalysisScope scope) {
        return scope.toSearchScope();
    }
}
