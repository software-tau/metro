package stau.metro.editor;

import com.intellij.codeInspection.InspectionProfile;
import com.intellij.openapi.project.Project;
import com.intellij.profile.ProfileChangeAdapter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/// Computes the hints of the open files of a project again when its inspection profile changes: they judge with the
/// metrics profile of the options of the inspection ([ProfileLimits#ofInspection]). The platform highlights the files
/// again by itself, but not their hints. Registered in `plugin.xml` as a listener of [ProfileChangeAdapter#TOPIC] of
/// each project.
public final class InspectionProfileRefresh implements ProfileChangeAdapter {

    private final Project project;

    public InspectionProfileRefresh(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public void profilesInitialized() {
        refresh();
    }

    @Override
    public void profileChanged(@NotNull InspectionProfile profile) {
        refresh();
    }

    @Override
    public void profileActivated(@Nullable InspectionProfile oldProfile, @Nullable InspectionProfile profile) {
        refresh();
    }

    private void refresh() {
        if (!project.isDisposed()) {
            EditorRefresh.refreshHints(project);
        }
    }
}
