package stau.metro.editor;

import com.intellij.codeInspection.ex.InspectionToolWrapper;
import com.intellij.openapi.project.Project;
import com.intellij.profile.codeInspection.InspectionProjectProfileManager;
import org.jetbrains.annotations.NotNull;
import stau.metro.profile.MetricsProfile;

/// The profile whose thresholds the editor and the check of the changes judge with, for who lets the user change it
/// with another purpose.
public final class EditorProfile {

    private EditorProfile() {
    }

    /// Whether they would judge with the profile once it is the last used one: not when the inspection has a profile of
    /// its own, nor when this one has nothing for the editor ([ProfileLimits]).
    public static boolean wouldBe(@NotNull Project project, @NotNull MetricsProfile profile) {
        final InspectionToolWrapper<?, ?> wrapper = InspectionProjectProfileManager.getInstance(project)
                .getCurrentProfile().getInspectionTool(ThresholdInspection.SHORT_NAME, project);
        final boolean followsTheLast = wrapper == null
                || !(wrapper.getTool() instanceof ThresholdInspection inspection)
                || ProfileLimits.LAST_USED.equals(inspection.profile);
        return followsTheLast && !ProfileLimits.of(profile).enabledLocalMetricsWithLimits().isEmpty();
    }
}
