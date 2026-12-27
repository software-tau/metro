package stau.metro.ui.results;

import com.intellij.openapi.project.Project;
import com.intellij.ui.components.ActionLink;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.SharedFile;

import java.util.List;

/// Says above the results, in a notice for each, which of the files of the project that they depend on cannot be read
/// ([SharedFile]): the list of excluded code and the accepted values, without which the results are others. Beside it,
/// a link opens the file.
final class DamagedFilesNotice {

    // Of the list of excluded code and of the accepted values, in this order
    private final OfFile excludedCode = new OfFile();
    private final OfFile acceptances = new OfFile();

    /// The notice of a file, which has something to say while the file cannot be read.
    private static final class OfFile {

        private final NoticeStrip strip = new NoticeStrip();
        private final ActionLink open = strip.addLink(this::open);
        private @Nullable SharedFile file = null;

        // null while nobody has read the file
        void refresh(@Nullable SharedFile file) {
            this.file = file;
            final @Nls String problem = file == null ? null : file.problem();
            if (problem == null) {
                strip.beSilent();
            } else {
                open.setText(MetroBundle.message("shared.file.open"));
                strip.say(true, List.of(problem + " " + file.consequence()));
            }
        }

        private void open() {
            if (file != null) {
                file.open();
            }
        }
    }

    @NotNull List<NoticeStrip> strips() {
        return List.of(excludedCode.strip, acceptances.strip);
    }

    /// Whether the list of excluded code cannot be read, so that nothing can be said of it.
    static boolean isListDamaged(@NotNull Project project) {
        final ProjectRunSettings settings = project.getServiceIfCreated(ProjectRunSettings.class);
        return settings != null && settings.getFile().isDamaged();
    }

    /// Follows the files, in the language of the plugin. It asks for no component that nobody has used yet: its file
    /// would be read in the EDT, and it says itself when it is read.
    void refresh(@NotNull Project project) {
        final ProjectRunSettings settings = project.getServiceIfCreated(ProjectRunSettings.class);
        excludedCode.refresh(settings == null ? null : settings.getFile());
        final ProjectBaseline baseline = project.getServiceIfCreated(ProjectBaseline.class);
        acceptances.refresh(baseline == null ? null : baseline.getFile());
    }

    // For tests: what it says, a text for each file
    @NotNull List<String> texts() {
        return strips().stream().flatMap(strip -> strip.lines().stream()).toList();
    }
}
