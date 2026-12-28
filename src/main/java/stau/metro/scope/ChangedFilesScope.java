package stau.metro.scope;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.run.TraversedFiles;

import java.util.Collection;
import java.util.List;

/// The scope that measures only the files changed since a reference (a branch or a commit), and the changes not yet
/// committed, within another scope (the whole project, usually). What the user picks is a recipe: it holds the
/// reference and the other scope and no files, and [#resolve] lists them when a run starts, so that a recalculation
/// sees the files changed since the previous one. The metrics of packages, modules and the project of a run over this
/// scope cover only these files, which its name says.
public final class ChangedFilesScope extends AnalysisScope {

    private final String reference;
    private final @Nullable AnalysisScope within;
    private final @Nullable VirtualFile directory;

    /// The scope of the reference within `within`, whose files are still to be listed with [#resolve].
    ///
    /// @param within the scope the files must belong to, or `null` for the whole project
    public ChangedFilesScope(@NotNull Project project, @NotNull String reference, @Nullable AnalysisScope within) {
        this(project, reference, within, null);
    }

    /// As [#ChangedFilesScope(Project, String, AnalysisScope)], with the repository that `directory` is in among those
    /// of the project even if the IDE has not registered it ([ChangedFilesProvider#changedFiles(Project, String,
    /// VirtualFile)]): for the command line, which measures the project as soon as it is open.
    ///
    /// @param directory the project directory, or `null` for the repositories that the IDE knows only
    public ChangedFilesScope(@NotNull Project project, @NotNull String reference, @Nullable AnalysisScope within,
                             @Nullable VirtualFile directory) {
        this(project, reference, within, directory, List.of());
    }

    private ChangedFilesScope(@NotNull Project project, @NotNull String reference, @Nullable AnalysisScope within,
                              @Nullable VirtualFile directory, @NotNull Collection<? extends VirtualFile> files) {
        super(project, files);
        this.reference = reference;
        this.within = within;
        this.directory = directory;
    }

    public @NotNull String getReference() {
        return reference;
    }

    /// The scope the files must belong to, or `null` for the whole project.
    public @Nullable AnalysisScope getWithin() {
        return within;
    }

    /// A scope of the same reference with the files that changed now, the ones that belong to the scope it is within.
    /// Runs the version control system, so not in the EDT.
    ///
    /// @throws ChangedFilesException if there is no provider, or the reference does not exist
    public @NotNull ChangedFilesScope resolve() {
        final Project project = getProject();
        final ChangedFilesProvider provider = provider();
        if (within != null && !ReadAction.computeBlocking(within::isValid)) {
            // the module or the directory is gone: the run finds this scope invalid too and measures nothing
            return new ChangedFilesScope(project, reference, within, directory, List.of());
        }
        final List<VirtualFile> changed = changedFiles(provider);
        if (within == null) {
            return new ChangedFilesScope(project, reference, null, directory, changed);
        }
        listFilesOf(within);
        final List<VirtualFile> files =
                ReadAction.computeBlocking(() -> changed.stream()
                        .filter(file -> TraversedFiles.isInScope(within, file)).toList());
        return new ChangedFilesScope(project, reference, within, directory, files);
    }

    /// The files that changed now, whether they belong to the scope it is within or not. Runs the version control
    /// system, so not in the EDT.
    ///
    /// @throws ChangedFilesException if there is no provider, or the reference does not exist
    public @NotNull List<VirtualFile> changedFiles() {
        return changedFiles(provider());
    }

    private List<VirtualFile> changedFiles(ChangedFilesProvider provider) {
        return directory == null ? provider.changedFiles(getProject(), reference)
                : provider.changedFiles(getProject(), reference, directory);
    }

    private ChangedFilesProvider provider() {
        final ChangedFilesProvider provider =
                directory == null ? providerFor(getProject()) : providerFor(getProject(), directory);
        if (provider == null) {
            throw new ChangedFilesException(MetroBundle.message("scope.changed-files.no-vcs"));
        }
        return provider;
    }

    // A module or a directory lists its files the first time it is asked whether it contains one, and keeps them
    // until it is invalidated: listed again, it sees the files created since the previous run. The listing takes a
    // read action for each file, so it is done here, before the read action that filters the changed files, which
    // would otherwise hold off the writes of the IDE for as long as a whole module takes to list. The project and the
    // named scopes answer from the index of the project without listing anything.
    private static void listFilesOf(AnalysisScope scope) {
        scope.invalidate();
        final int type = scope.getScopeType();
        if (type != AnalysisScope.PROJECT && type != AnalysisScope.CUSTOM) {
            scope.getFileCount();
        }
    }

    /// The first provider that serves the project, if any: the scope is offered only then.
    public static @Nullable ChangedFilesProvider providerFor(@NotNull Project project) {
        for (ChangedFilesProvider provider : ChangedFilesProvider.EP_NAME.getExtensionList()) {
            if (provider.isAvailable(project)) {
                return provider;
            }
        }
        return null;
    }

    // The first provider that serves the project or the directory, which may be in a repository the project does not
    // know yet
    private static @Nullable ChangedFilesProvider providerFor(@NotNull Project project,
                                                              @NotNull VirtualFile directory) {
        for (ChangedFilesProvider provider : ChangedFilesProvider.EP_NAME.getExtensionList()) {
            if (provider.isAvailable(project, directory)) {
                return provider;
            }
        }
        return null;
    }

    @Override
    public @NotNull @Nls String getDisplayName() {
        if (within == null) {
            return MetroBundle.message("scope.changed-files.name", reference);
        }
        if (within.getScopeType() == AnalysisScope.PROJECT) {
            return ScopeName.withTestsNote(within, MetroBundle.message("scope.changed-files.name", reference));
        }
        return MetroBundle.message("scope.changed-files.name.within", reference, ScopeName.of(within));
    }

    @Override
    public @NotNull @Nls String getShortenName() {
        return getDisplayName();
    }

    /// Valid while the scope it is within is: not once its module is removed or its directory deleted.
    @Override
    public boolean isValid() {
        return within == null || within.isValid();
    }

    /// What the name does not say: the aggregates of a run over this scope are partial.
    public @NotNull @Nls String getCoverageNotice() {
        return MetroBundle.message("scope.changed-files.coverage", reference);
    }
}
