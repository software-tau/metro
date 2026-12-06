package stau.metro.scope;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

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

    /// The scope of the reference within `within`, whose files are still to be listed with [#resolve].
    ///
    /// @param within the scope the files must belong to, or `null` for the whole project
    public ChangedFilesScope(@NotNull Project project, @NotNull String reference, @Nullable AnalysisScope within) {
        this(project, reference, within, List.of());
    }

    private ChangedFilesScope(@NotNull Project project, @NotNull String reference, @Nullable AnalysisScope within,
                              @NotNull Collection<? extends VirtualFile> files) {
        super(project, files);
        this.reference = reference;
        this.within = within;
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
        final ChangedFilesProvider provider = providerFor(project);
        if (provider == null) {
            throw new ChangedFilesException(MetroBundle.message("scope.changed-files.no-vcs"));
        }
        if (within != null && !ReadAction.computeBlocking(within::isValid)) {
            // the module or the directory is gone: the run finds this scope invalid too and measures nothing
            return new ChangedFilesScope(project, reference, within, List.of());
        }
        final List<VirtualFile> changed = provider.changedFiles(project, reference);
        if (within == null) {
            return new ChangedFilesScope(project, reference, null, changed);
        }
        listFilesOf(within);
        final List<VirtualFile> files =
                ReadAction.computeBlocking(() -> changed.stream().filter(within::contains).toList());
        return new ChangedFilesScope(project, reference, within, files);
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
