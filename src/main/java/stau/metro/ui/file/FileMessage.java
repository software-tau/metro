package stau.metro.ui.file;

import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.ui.components.ActionLink;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.ProjectRunSettingsConfigurable;
import stau.metro.settings.StauMetroConfigurable;

import java.awt.event.ActionListener;
import java.util.Objects;

/// What the tab of the current file says when there are no values to show: why, in a sentence, and a link to the options
/// that leave the file out, if they are the reason: those of the measurement, or the list of excluded code of the
/// project.
final class FileMessage extends TabMessage {

    private final Project project;

    FileMessage(@NotNull Project project) {
        this.project = project;
    }

    /// @param state one without values
    void show(@NotNull FileState state) {
        show(Objects.requireNonNull(FileTexts.message(state)), linkOf(state));
    }

    private @Nullable ActionLink linkOf(FileState state) {
        return switch (state.kind()) {
            case LEFT_OUT -> new ActionLink(MetroBundle.message("toolwindow.empty.settings"),
                    (ActionListener) event -> ShowSettingsUtil.getInstance()
                            .showSettingsDialog(project, StauMetroConfigurable.class));
            case EXCLUDED -> new ActionLink(MetroBundle.message("file.excluded.edit"),
                    (ActionListener) event -> ProjectRunSettingsConfigurable.show(project));
            default -> null;
        };
    }
}
