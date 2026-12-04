package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.profile.MetricsProfile;

/// The scope and the profile of the last calculation started in a project, for Repeat Last Calculation. Kept in
/// memory only: a scope does not outlive the session.
@Service(Service.Level.PROJECT)
public final class LastCalculation {

    /// What a calculation was asked for: the scope and the profile. The profile may be reloaded or deleted afterwards,
    /// so the repetition checks it is still there.
    public record Request(@NotNull AnalysisScope scope, @NotNull MetricsProfile profile) {
    }

    private volatile @Nullable Request last = null;

    public static @NotNull LastCalculation getInstance(@NotNull Project project) {
        return project.getService(LastCalculation.class);
    }

    public void remember(@NotNull AnalysisScope scope, @NotNull MetricsProfile profile) {
        last = new Request(scope, profile);
    }

    /// Forgets the last calculation: Repeat Last Calculation has nothing to repeat until the next one.
    public void clear() {
        last = null;
    }

    public @Nullable Request get() {
        return last;
    }
}
