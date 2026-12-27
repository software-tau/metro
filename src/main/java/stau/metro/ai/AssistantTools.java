package stau.metro.ai;

import com.intellij.openapi.application.ApplicationManager;
import org.jetbrains.annotations.NonNls;

/// The tools that an AI assistant can call through the MCP server of the IDE (the module `stau.metro.mcp`), for the
/// texts that speak of them. It uses nothing of the MCP Server plugin, which may be disabled.
public final class AssistantTools {

    /// The name of the tool that gives the metrics of a file as its code is now.
    public static final @NonNls String FILE_METRICS = "get_file_code_metrics";
    /// The name of the tool that gives the hot spots of the last run.
    public static final @NonNls String HOT_SPOTS = "list_code_metric_hot_spots";
    /// The name of the tool that gives what a metric measures.
    public static final @NonNls String EXPLANATION = "explain_code_metric";

    /// The id of the page of the server in the settings of the IDE.
    public static final @NonNls String SETTINGS_PAGE = "com.intellij.mcpserver.settings";

    // The extension point that the module registers the tools in
    private static final @NonNls String TOOLSETS = "com.intellij.mcpServer.mcpToolset";

    private AssistantTools() {
    }

    /// Whether the IDE has the tools: its MCP Server plugin is loaded, and the module with it. Whether the user has
    /// turned the server on is not known, as only an internal API says it.
    public static boolean areLoaded() {
        return ApplicationManager.getApplication().getExtensionArea().hasExtensionPoint(TOOLSETS);
    }
}
