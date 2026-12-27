package stau.metro.frequency;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.SmartPsiElementPointer;
import com.intellij.util.concurrency.ThreadingAssertions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.hotspots.HotSpot;
import stau.metro.run.ElementFiles;
import stau.metro.run.MetricsRun;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// Counts the commits that changed the file of each hot spot of a run, with the provider of the version control system
/// of the project.
///
/// The count is of the file and not of the element: all the hot spots of a file have the same one. A package, a module,
/// a file type and the project have none, nor has an element of a run read from a snapshot, which keeps no elements.
public final class ChangeFrequencyCounter {

    private record Located(@NotNull HotSpot hotSpot, @NotNull VirtualFile file) {
    }

    private ChangeFrequencyCounter() {
    }

    /// @return whether something can count the commits of the project. Cheap, and safe to call in the EDT.
    public static boolean isAvailable(@NotNull Project project) {
        return providerOf(project) != null;
    }

    /// Off the EDT and without a read action: the file of each element is read in a short one of its own, so that no
    /// write waits for the version control system.
    ///
    /// @param since the day to count from
    public static @NotNull ChangeFrequency count(@NotNull Project project, @NotNull MetricsRun run,
                                                 @NotNull List<HotSpot> hotSpots, @NotNull LocalDate since) {
        ThreadingAssertions.assertBackgroundThread();
        final CommitCountProvider provider = providerOf(project);
        if (provider == null) {
            return ChangeFrequency.NONE;
        }
        final List<Located> located = new ArrayList<>(hotSpots.size());
        for (HotSpot hotSpot : hotSpots) {
            ProgressManager.checkCanceled();
            final VirtualFile file = fileOf(run, hotSpot);
            if (file != null) {
                located.add(new Located(hotSpot, file));
            }
        }
        if (located.isEmpty()) {
            return ChangeFrequency.NONE;
        }
        final Set<VirtualFile> files = new HashSet<>();
        located.forEach(each -> files.add(each.file()));
        final CommitCounts counts = provider.count(project, files, since);
        final Map<MetricLevel, Map<String, Integer>> commits = new EnumMap<>(MetricLevel.class);
        for (Located each : located) {
            final Integer count = counts.commits().get(each.file());
            if (count != null) {
                commits.computeIfAbsent(each.hotSpot().level(), level -> new HashMap<>())
                        .put(each.hotSpot().element(), count);
            }
        }
        return new ChangeFrequency(since, commits, counts.problems());
    }

    /// The commits that changed some files, whatever is in them. Off the EDT and without a read action.
    ///
    /// @param since the day to count from
    /// @return no counts when nothing can count the commits of the project
    public static @NotNull CommitCounts count(@NotNull Project project, @NotNull Set<VirtualFile> files,
                                              @NotNull LocalDate since) {
        ThreadingAssertions.assertBackgroundThread();
        final CommitCountProvider provider = providerOf(project);
        return provider == null ? new CommitCounts(Map.of(), List.of()) : provider.count(project, files, since);
    }

    private static @Nullable VirtualFile fileOf(@NotNull MetricsRun run, @NotNull HotSpot hotSpot) {
        if (hotSpot.level().isAggregate()) {
            return null;
        }
        final SmartPsiElementPointer<?> pointer =
                run.getResults(hotSpot.level()).getElementPointerForMeasuredObject(hotSpot.element());
        return pointer == null ? null : ReadAction.computeBlocking(() -> ElementFiles.fileOf(pointer));
    }

    private static @Nullable CommitCountProvider providerOf(@NotNull Project project) {
        for (CommitCountProvider provider : CommitCountProvider.EP_NAME.getExtensionList()) {
            if (provider.isAvailable(project)) {
                return provider;
            }
        }
        return null;
    }
}
