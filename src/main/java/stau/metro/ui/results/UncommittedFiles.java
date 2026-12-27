package stau.metro.ui.results;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Ref;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.changes.LocalChangesProvider;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.ElementFiles;
import stau.metro.run.MetricsRun;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/// Counts the files with changes that are not committed among those whose values a baseline is about to accept: it would
/// accept the values of a work in course, and nothing would tell them from then on.
final class UncommittedFiles {

    /// The user cancelled the search.
    static final int CANCELLED = -1;

    private UncommittedFiles() {
    }

    /// From the EDT, under a progress that can be cancelled, as the IDE may have to look at the whole working copy.
    ///
    /// @param projectKeys by level, the key in the whole project of each element that has another one in the run
    /// @param before      what the project accepts now
    /// @param after       what it would accept
    /// @return how many there are, none without version control, or [#CANCELLED]
    static int count(@NotNull Project project, @NotNull MetricsRun run, @NotNull MetricsProfile profile,
                     @NotNull Map<MetricLevel, Map<String, String>> projectKeys, @NotNull Acceptances before,
                     @NotNull Acceptances after) {
        final Set<String> elements = after.all().stream()
                .filter(acceptance -> isNew(acceptance, before.get(acceptance.key()))).map(Acceptance::element)
                .collect(Collectors.toSet());
        final LocalChangesProvider provider = elements.isEmpty() ? null : providerOf(project);
        if (provider == null) {
            return 0;
        }
        final Ref<Integer> count = Ref.create(0);
        final boolean completed = ProgressManager.getInstance().runProcessWithProgressSynchronously(() -> {
            final Set<VirtualFile> files = provider.changedFiles(project);
            if (!files.isEmpty()) {
                files.retainAll(filesOf(run, profile, projectKeys, elements));
            }
            count.set(files.size());
        }, MetroBundle.message("baseline.uncommitted.progress"), true, project);
        return completed ? count.get() : CANCELLED;
    }

    private static boolean isNew(Acceptance acceptance, @Nullable Acceptance before) {
        return before == null || before.value() != acceptance.value();
    }

    private static @Nullable LocalChangesProvider providerOf(Project project) {
        return LocalChangesProvider.EP_NAME.getExtensionList().stream()
                .filter(provider -> provider.isAvailable(project)).findFirst().orElse(null);
    }

    // The files that declare the elements; a package or a module has none
    private static Set<VirtualFile> filesOf(MetricsRun run, MetricsProfile profile,
                                            Map<MetricLevel, Map<String, String>> projectKeys, Set<String> elements) {
        final Set<VirtualFile> files = new HashSet<>();
        Acceptances.beyondThresholds(run, profile).forEach((level, beyond) -> {
            if (level.isAggregate()) {
                return;
            }
            final Map<String, String> keys = projectKeys.getOrDefault(level, Map.of());
            for (final String element : beyond) {
                ProgressManager.checkCanceled();
                final VirtualFile file = elements.contains(keys.getOrDefault(element, element))
                        ? ReadAction.computeBlocking(() -> ElementFiles.fileOf(
                                run.getResults(level).getElementPointerForMeasuredObject(element))) : null;
                if (file != null) {
                    files.add(file);
                }
            }
        });
        return files;
    }
}
