package stau.metro.mcp;

import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

/// Why a tool has no answer, written for the model that called it: what is wrong and what to do about it. The tool
/// answers with it as an error ([MetricsToolset]).
final class ToolError extends RuntimeException {

    ToolError(@NonNls @NotNull String message) {
        // it is an answer, not a failure of the plugin: its stack says nothing
        super(message, null, false, false);
    }
}
