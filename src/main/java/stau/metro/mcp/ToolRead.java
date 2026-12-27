package stau.metro.mcp;

import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.IndexNotReadyException;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;

import java.util.function.Supplier;

/// Reads the code for a tool: in a read action that gives way to the edits of the user and starts again, and ends when
/// the assistant cancels the call. The tools are called in background threads, outside a read action.
final class ToolRead {

    private ToolRead() {
    }

    /// Unlike a run, it does not wait for the IDE to index the project, which may take longer than the assistant waits.
    ///
    /// @param read may be called several times, so it only reads
    /// @throws ToolError while the IDE is indexing
    static <T> @NotNull T compute(@NotNull Project project, @NotNull Supplier<@NotNull T> read) {
        try {
            return ReadAction.nonBlocking(() -> {
                if (DumbService.isDumb(project)) {
                    throw indexing();
                }
                return read.get();
            }).withDocumentsCommitted(project).executeSynchronously();
        } catch (IndexNotReadyException e) {
            throw indexing();
        }
    }

    private static ToolError indexing() {
        return new ToolError("The IDE is indexing the project, and there are no metrics until it finishes. "
                + "Wait a minute and call the tool again.");
    }
}
