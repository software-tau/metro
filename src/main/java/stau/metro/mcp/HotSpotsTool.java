package stau.metro.mcp;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ai.AssistantTools;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.export.JsonWriter;
import stau.metro.export.PsiSourceLocator;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.run.ElementFiles;
import stau.metro.run.RowKeys;
import stau.metro.thresholds.Severity;
import stau.metro.ui.MeasureProject;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/// The hot spots of the last run of the project ([LastRun]), without what the project accepts, the worst first. They
/// are judged with the thresholds that the profile had when the run finished, which the answer has: if they have been
/// edited since then, the Summary may show others.
final class HotSpotsTool {

    /// How many hot spots an answer has at most, whatever it is asked for.
    static final int MAX_HOT_SPOTS = 50;
    /// How many it has when it is asked for none.
    static final int DEFAULT_HOT_SPOTS = 20;

    private static final @NonNls String ALL = "all";
    private static final @NonNls String WHOLE_PROJECT = ".";

    private HotSpotsTool() {
    }

    /// @param path     the file or directory that the hot spots are in, as [ProjectPath#find] takes it; blank or `.`
    ///                 for the whole project
    /// @param severity `error`, `warning` or `all`
    /// @param limit    how many at most
    /// @throws ToolError if there is no run, or a parameter is wrong
    static @NonNls @NotNull String answer(@NotNull Project project, @NonNls @NotNull String path,
                                          @NonNls @NotNull String severity, int limit) {
        final Severity asked = severityOf(severity);
        final ProjectPath under = path.isBlank() || path.strip().equals(WHOLE_PROJECT) ? null
                : ProjectPath.find(project, path);
        final RunHotSpots run = LastRun.getInstance(project).get();
        if (run == null) {
            throw new ToolError("The metrics of the project have not been calculated in this session of the IDE. Ask "
                    + "the user to run '" + MeasureProject.text() + "' in the Stau Metro tool window and call this "
                    + "tool again, or call " + AssistantTools.FILE_METRICS + ", which needs no run.");
        }
        final List<RunHotSpots.Place> matching = ToolRead.compute(project,
                () -> run.notAccepted(ProjectBaseline.acceptancesOf(project)).stream()
                        .filter(place -> asked == null || place.hotSpot().severity() == asked)
                        .filter(place -> under == null || isUnder(under, place)).toList());
        final List<RunHotSpots.Place> page = matching.stream()
                .limit(limit <= 0 ? DEFAULT_HOT_SPOTS : Math.min(limit, MAX_HOT_SPOTS)).toList();
        refresh(project, page);
        return ToolRead.compute(project, () -> json(project, run, matching.size(), page));
    }

    // null for every one
    private static @Nullable Severity severityOf(String severity) {
        final String asked = severity.strip().toLowerCase(Locale.ROOT);
        if (asked.isEmpty() || asked.equals(ALL)) {
            return null;
        }
        for (final Severity each : List.of(Severity.WARNING, Severity.ERROR)) {
            if (asked.equals(MetricJson.severity(each))) {
                return each;
            }
        }
        throw new ToolError("The severity '" + severity + "' does not exist. Use 'error', 'warning' or 'all'.");
    }

    private static boolean isUnder(ProjectPath path, RunHotSpots.Place place) {
        final VirtualFile file = ElementFiles.fileOf(place.pointer());
        return file != null && VfsUtilCore.isAncestor(path.file(), file, false);
    }

    // The assistant may have just written them to the disk
    private static void refresh(Project project, List<RunHotSpots.Place> places) {
        final Set<VirtualFile> files = ToolRead.compute(project, () -> {
            final Set<VirtualFile> found = new LinkedHashSet<>();
            places.stream().map(place -> ElementFiles.fileOf(place.pointer())).filter(Objects::nonNull)
                    .forEach(found::add);
            return found;
        });
        if (!files.isEmpty()) {
            VfsUtil.markDirtyAndRefresh(false, false, false, files.toArray(VirtualFile.EMPTY_ARRAY));
        }
    }

    private static String json(Project project, RunHotSpots run, int matching, List<RunHotSpots.Place> page) {
        final VirtualFile root = PsiSourceLocator.directoryOf(project);
        final Set<Metric> metrics = new LinkedHashSet<>();
        page.forEach(place -> place.hotSpot().crossings().forEach(crossing -> metrics.add(crossing.metric())));
        return MetricJson.object(json -> {
            json.name("measuredAt").value(run.measuredAt());
            json.name("scope").value(run.scope());
            json.name("profile").value(run.profile());
            json.name("hotSpotCount").value(matching);
            if (page.size() < matching) {
                json.name("hotSpotsLeftOut").value(matching - page.size());
            }
            MetricJson.incomplete(json, run.failed(), run.partial());
            if (page.stream().anyMatch(place -> hasChanged(run, place))) {
                json.name("note").value("The code of the hot spots with changedSinceRun has changed after the run. "
                        + "Call " + AssistantTools.FILE_METRICS + " for the values that it has now.");
            }
            MetricJson.metrics(json, metrics, metric -> run.limits().getOrDefault(metric, List.of()));
            json.name("hotSpots").beginArray();
            page.forEach(place -> write(json, run, place, root));
            json.endArray();
        });
    }

    // Nothing if its code is gone, or is not under the directory
    private static void locate(JsonWriter json, SmartPsiElementPointer<?> pointer, VirtualFile root) {
        final PsiElement element = pointer.getElement();
        final VirtualFile file = ElementFiles.fileOf(pointer);
        final String path = file == null ? null : VfsUtilCore.getRelativePath(file, root, '/');
        final Document document = path == null ? null : FileDocumentManager.getInstance().getDocument(file);
        if (element != null && document != null) {
            json.name("file").value(path);
            MetricJson.lines(json, document, element.getNavigationElement().getTextRange());
        }
    }

    private static boolean hasChanged(RunHotSpots run, RunHotSpots.Place place) {
        final VirtualFile file = ElementFiles.fileOf(place.pointer());
        return file != null && file.isValid() && run.start().isBeforeChangeOf(file);
    }

    private static void write(JsonWriter json, RunHotSpots run, RunHotSpots.Place place,
                              @Nullable VirtualFile root) {
        final HotSpot hotSpot = place.hotSpot();
        json.beginObject(true);
        json.name("element").value(RowKeys.plain(hotSpot.element()));
        json.name("kind").value(MetricJson.kind(hotSpot.level()));
        json.name("severity").value(MetricJson.severity(hotSpot.severity()));
        if (root != null && place.pointer() != null) {
            locate(json, place.pointer(), root);
        }
        if (hasChanged(run, place)) {
            json.name("changedSinceRun").value(true);
        }
        json.name("beyondThresholds").beginArray();
        for (final Crossing crossing : hotSpot.crossings()) {
            json.beginObject().name("metric").value(crossing.metric().getId());
            MetricJson.value(json.name("value"), crossing.value());
            json.name("severity").value(MetricJson.severity(crossing.severity())).endObject();
        }
        json.endArray();
        json.endObject();
    }
}
