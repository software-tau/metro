package stau.metro.mcp;

import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.ai.AssistantTools;
import stau.metro.core.Metric;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.LiveValue;
import stau.metro.editor.MeasuredElement;
import stau.metro.export.JsonWriter;
import stau.metro.run.RowKeys;
import stau.metro.thresholds.Limit;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/// The metrics of the classes and methods of a file as its code is now ([FileMetrics]): the values that the editor and
/// the Current File tab show, with the same thresholds and accepted values.
final class FileMetricsTool {

    /// How many elements an answer has at most, the worst first.
    static final int MAX_ELEMENTS = 60;

    private FileMetricsTool() {
    }

    /// @param path the file, as [ProjectPath#find] takes it
    /// @throws ToolError if the file has no metrics
    static @NonNls @NotNull String answer(@NotNull Project project, @NonNls @NotNull String path) {
        final ProjectPath found = ProjectPath.find(project, path);
        if (found.file().isDirectory()) {
            throw new ToolError("'" + path + "' is a directory. Call this tool once for each file, or call "
                    + AssistantTools.HOT_SPOTS + " with the directory.");
        }
        // The assistant may have just written it to the disk
        VfsUtil.markDirtyAndRefresh(false, false, false, found.file());
        return ToolRead.compute(project, () -> read(project, found));
    }

    private static String read(Project project, ProjectPath path) {
        final VirtualFile file = path.file();
        final PsiFile psiFile = file.isValid() ? PsiManager.getInstance(project).findFile(file) : null;
        final Document document = FileDocumentManager.getInstance().getDocument(file);
        if (psiFile == null || document == null || !ProjectFileIndex.getInstance(project).isInContent(file)
                || !FileMetrics.measures(psiFile)) {
            throw new ToolError("Stau Metro does not measure '" + path.relative() + "'. It measures the Java and "
                    + "Kotlin source files of the project, but not those that the project excludes from the metrics.");
        }
        return json(path.relative(), FileMetrics.of(psiFile, false), document);
    }

    private static String json(String path, FileMetrics metrics, Document document) {
        final List<MeasuredElement> elements = metrics.elements();
        final List<MeasuredElement> worst =
                elements.stream().sorted(MeasuredElement.WORST_FIRST).limit(MAX_ELEMENTS).toList();
        return MetricJson.object(json -> {
            json.name("file").value(path);
            json.name("profile").value(metrics.profileName());
            json.name("elementCount").value(elements.size());
            json.name("elementsBeyondThresholds")
                    .value(elements.stream().filter(element -> !element.beyond().isEmpty()).count());
            if (worst.size() < elements.size()) {
                json.name("elementsLeftOut").value(elements.size() - worst.size());
            }
            MetricJson.incomplete(json, metrics.failedMetrics(), Set.of());
            final Map<Metric, List<Limit>> limits = limitsIn(worst);
            MetricJson.metrics(json, limits.keySet(), limits::get);
            json.name("elements").beginArray();
            worst.forEach(element -> write(json, element, document));
            json.endArray();
        });
    }

    private static Map<Metric, List<Limit>> limitsIn(List<MeasuredElement> elements) {
        final Map<Metric, List<Limit>> limits = new LinkedHashMap<>();
        elements.forEach(element -> element.values()
                .forEach(value -> limits.putIfAbsent(value.metric(), value.assessment().limits())));
        return limits;
    }

    private static void write(JsonWriter json, MeasuredElement element, Document document) {
        json.beginObject(true);
        json.name("element").value(RowKeys.plain(element.key()));
        json.name("kind").value(MetricJson.kind(element.level()));
        MetricJson.lines(json, document, element.range());
        if (!element.beyond().isEmpty()) {
            json.name("severity").value(MetricJson.severity(element.severity()));
            ids(json, "beyondThresholds", element.beyond());
        }
        if (!element.accepted().isEmpty()) {
            ids(json, "acceptedByTheProject", element.accepted());
        }
        json.name("values").beginObject(true);
        element.values().forEach(value -> MetricJson.value(json.name(value.metric().getId()), value.value()));
        json.endObject();
        json.endObject();
    }

    private static void ids(JsonWriter json, @NonNls String name, List<LiveValue> values) {
        json.name(name).beginArray(true);
        values.forEach(value -> json.value(value.metric().getId()));
        json.endArray();
    }
}
