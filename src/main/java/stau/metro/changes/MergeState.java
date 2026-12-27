package stau.metro.changes;

import com.intellij.openapi.extensions.ExtensionPointName;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;

/// Tells whether the next commit concludes a merge: what it brings is the work of others, so the commit check leaves it
/// alone. Implemented for each version control system that can tell.
public interface MergeState {

    ExtensionPointName<MergeState> EP_NAME = ExtensionPointName.create("stau.metro.mergeState");

    /// @param paths those of the files that the commit takes: a project can have several repositories, and what is
    ///              committed in one says nothing of a merge in another
    boolean isMerging(@NotNull Project project, @NotNull Collection<@NonNls String> paths);

    /// Whether a commit of the files concludes a merge in the version control system that has them.
    static boolean of(@NotNull Project project, @NotNull Collection<@NonNls String> paths) {
        return EP_NAME.getExtensionList().stream().anyMatch(each -> each.isMerging(project, paths));
    }
}
