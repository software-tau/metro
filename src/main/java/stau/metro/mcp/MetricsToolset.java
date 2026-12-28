package stau.metro.mcp;

import com.intellij.concurrency.ThreadContext;
import com.intellij.mcpserver.McpCallInfoKt;
import com.intellij.mcpserver.McpToolCallResult;
import com.intellij.mcpserver.McpToolset;
import com.intellij.mcpserver.annotations.McpDescription;
import com.intellij.mcpserver.annotations.McpTool;
import com.intellij.mcpserver.annotations.McpToolHintValue;
import com.intellij.mcpserver.annotations.McpToolHints;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.ai.AssistantTools;

import java.util.function.Function;

/// The tools of Stau Metro that the MCP server of the IDE offers to an AI assistant, once the user turns the server on
/// in its settings. They only read, and only inside the project that the server resolves for the call.
///
/// The server finds the tools by reflection, with Kotlin: each is a public method with [McpTool], and its arguments are
/// the parameters, by their names (the build compiles with `-parameters`) and their descriptions. A parameter of a Java
/// method is always mandatory there, so each one has a value that asks for nothing special. The result is a
/// [McpToolCallResult], as the server takes a schema out of any other class of Java. It calls the method in a
/// coroutine, whose context is that of the thread.
///
/// The texts are for the model, in English: what each tool gives, when to use it and in which form.
public final class MetricsToolset implements McpToolset {

    private static final @NonNls String PATH_FORM = "relative to the project directory";

    /// They are not a trial: the server offers them without its option for the experimental ones.
    @Override
    public boolean isExperimental() {
        return false;
    }

    @McpTool(name = AssistantTools.FILE_METRICS, title = "Code metrics of a file")
    @McpToolHints(readOnlyHint = McpToolHintValue.TRUE, destructiveHint = McpToolHintValue.FALSE,
            idempotentHint = McpToolHintValue.TRUE, openWorldHint = McpToolHintValue.FALSE)
    @McpDescription(description = """
            Gives the code metrics of the classes and methods of one Java or Kotlin file, as its code is now: \
            cyclomatic and cognitive complexity, nesting, size, cohesion... with the thresholds of the metrics \
            profile of the user.
            Use it to find what to simplify in a file, and again after a change to check that the values are within \
            the thresholds. It needs no build. Metrics that take the whole project, such as coupling, are only \
            in the hot spots of a run.
            Returns JSON: 'metrics' has the id, name and thresholds of each metric; 'elements' has each class and \
            method, the worst first, with its lines, its 'values' by metric id and, in 'beyondThresholds', the \
            metrics to improve. Those in 'acceptedByTheProject' are known and left as they are. 'failedMetrics', if \
            there is any, has the metrics that could not be calculated. A ratio is a fraction: 0.25 is 25 %.""")
    public @NotNull McpToolCallResult getFileCodeMetrics(
            @McpDescription(description = "The file, " + PATH_FORM + ": src/main/java/com/acme/Shop.java")
            @NotNull String filePath) {
        return answer(project -> FileMetricsTool.answer(project, filePath));
    }

    @McpTool(name = AssistantTools.HOT_SPOTS, title = "Code metric hot spots of the project")
    @McpToolHints(readOnlyHint = McpToolHintValue.TRUE, destructiveHint = McpToolHintValue.FALSE,
            idempotentHint = McpToolHintValue.TRUE, openWorldHint = McpToolHintValue.FALSE)
    @McpDescription(description = """
            Lists the hot spots of the last time that the user calculated the code metrics of the project: the \
            methods, classes, packages and modules with values beyond a threshold, the worst first, without those \
            that the project accepts.
            Use it to choose what to refactor in the project or in a directory. It does not calculate anything: \
            'measuredAt' and 'scope' say when and what was measured, and 'changedSinceRun' marks the code that has \
            changed after that.
            Returns JSON: 'metrics' has the id, name and thresholds of each metric, as they were in that calculation; \
            'hotSpots' has each element with its file, its lines and its values beyond a threshold. \
            'failedMetrics' and 'partialMetrics', if there is any, have the metrics that could not be calculated, or \
            not for every file: there may be more hot spots of them. A ratio is a fraction: 0.25 is 25 %.""")
    public @NotNull McpToolCallResult listCodeMetricHotSpots(
            @McpDescription(description = "Only those inside this file or directory, " + PATH_FORM
                    + "; '.' for the whole project, packages and modules included")
            @NotNull String path,
            @McpDescription(description = "Only those of this severity: 'error', 'warning' or 'all'")
            @NotNull String severity,
            @McpDescription(description = "How many at most, from 1 to 50; 20 if you have no reason for another")
            int limit) {
        return answer(project -> HotSpotsTool.answer(project, path, severity, limit));
    }

    @McpTool(name = AssistantTools.EXPLANATION, title = "What a code metric measures")
    @McpToolHints(readOnlyHint = McpToolHintValue.TRUE, destructiveHint = McpToolHintValue.FALSE,
            idempotentHint = McpToolHintValue.TRUE, openWorldHint = McpToolHintValue.FALSE)
    @McpDescription(description = """
            Explains a code metric of the other tools: what it measures, how it is counted, what to do about a bad \
            value, and its thresholds in the metrics profile that the user has selected.
            Use it before you change code to improve a metric that you are not sure about, as the count may differ \
            from that of other tools.
            Returns JSON with a metric for each kind of element (method, class...) that the name fits.""")
    public @NotNull McpToolCallResult explainCodeMetric(
            @McpDescription(description = "The id of the metric in the answers of the other tools (method.cc), its "
                    + "name (Cyclomatic Complexity) or its abbreviation (v(G))")
            @NotNull String metric) {
        return answer(project -> ExplanationTool.answer(project, metric));
    }

    // The server handles what the call for its project throws, and a cancellation
    private static McpToolCallResult answer(Function<Project, String> tool) {
        final Project project = McpCallInfoKt.getProject(ThreadContext.currentThreadContext());
        try {
            return McpToolCallResult.Companion.text(tool.apply(project), null);
        } catch (ToolError e) {
            return McpToolCallResult.Companion.error(e.getMessage(), null);
        }
    }
}
