package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.PlatformCoreDataKeys;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.SmartPsiElementPointer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.ai.PromptCopy;
import stau.metro.ai.PromptSubject;
import stau.metro.ai.PromptValue;
import stau.metro.editor.LocalMetrics;
import stau.metro.hotspots.Crossing;
import stau.metro.hotspots.HotSpot;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.ElementFiles;
import stau.metro.run.MetricsRun;
import stau.metro.run.RunStart;
import stau.metro.thresholds.Limit;
import stau.metro.thresholds.ThresholdResolver;

import javax.swing.*;
import java.util.List;

/// Copy as AI Prompt, in the menu of a hot spot of the Summary: a text that asks an AI assistant to improve the
/// element, with the values of the run and the code as it is now ([PromptCopy]). Only for a method, a class or an
/// interface, and not in a run read from a snapshot, which does not know where the elements are.
final class CopyPromptAction extends DumbAwareAction {

    private final Project project;
    private final MetricsRun run;
    private final MetricsProfile profile;
    private final HotSpot hotSpot;
    private final SmartPsiElementPointer<?> pointer;

    private CopyPromptAction(@NotNull Project project, @NotNull MetricsRun run, @NotNull MetricsProfile profile,
                             @NotNull HotSpot hotSpot, @NotNull SmartPsiElementPointer<?> pointer) {
        super(MetroBundle.message("ai.copy.action"));
        this.project = project;
        this.run = run;
        this.profile = profile;
        this.hotSpot = hotSpot;
        this.pointer = pointer;
    }

    /// The item for a hot spot, none if there is no code to ask for.
    ///
    /// @param profile the profile of the run, whose thresholds the prompt gives
    static @NotNull List<CopyPromptAction> of(@NotNull Project project, @NotNull MetricsRun run,
                                              @NotNull MetricsProfile profile, @NotNull HotSpot hotSpot) {
        final SmartPsiElementPointer<?> pointer = PromptSubject.hasCode(hotSpot.level())
                ? run.getResults(hotSpot.level()).getElementPointerForMeasuredObject(hotSpot.element()) : null;
        return pointer == null ? List.of()
                : List.of(new CopyPromptAction(project, run, profile, hotSpot, pointer));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        final JComponent table = event.getData(PlatformCoreDataKeys.CONTEXT_COMPONENT) instanceof JComponent component
                ? component : null;
        PromptCopy.start(project, this::subject, () -> table == null ? null : PromptCopy.under(table));
    }

    // In a read action
    @Nullable PromptSubject subject() {
        final PsiElement element = pointer.getElement();
        if (element == null || !element.isValid()) {
            return null;
        }
        final VirtualFile file = ElementFiles.fileOf(pointer);
        return PromptSubject.of(hotSpot.level(), hotSpot.element(), element, values(),
                file != null && RunStart.of(run).isBeforeChangeOf(file));
    }

    // Those that the project has not accepted, unless it has accepted them all
    private List<PromptValue> values() {
        return hotSpot.crossings().stream()
                .filter(crossing -> hotSpot.isAccepted() || !hotSpot.isAccepted(crossing))
                .map(crossing -> new PromptValue(crossing.metric(), crossing.value(), limitsOf(crossing),
                        LocalMetrics.isLocal(crossing.metric()))).toList();
    }

    private List<Limit> limitsOf(Crossing crossing) {
        final List<Limit> limits = ThresholdResolver.warningLimits(profile.getMetricInstance(crossing.metric()));
        return limits.isEmpty() ? List.of(crossing.limit()) : limits;
    }
}
