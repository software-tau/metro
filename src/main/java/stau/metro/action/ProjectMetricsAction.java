package stau.metro.action;

import com.intellij.analysis.AnalysisScope;
import com.intellij.analysis.AnalysisUIOptions;
import com.intellij.analysis.BaseAnalysisAction;
import com.intellij.analysis.BaseAnalysisActionDialog;
import com.intellij.analysis.dialog.ModelScopeItem;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.project.Project;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.profile.ProfileSelectionPanel;
import stau.metro.ui.scope.ChangedFilesChoice;

import javax.swing.*;
import java.util.List;

/// Calculate Metrics: asks for the scope, the profile and whether to show only the results beyond a threshold,
/// calculates the metrics of the selected profile and opens the results in the tool window ([MetricsLauncher]). The
/// dialog can also limit the scope to the files changed since a branch or a commit. When there is nothing to show, it
/// says why instead.
public class ProjectMetricsAction extends BaseAnalysisAction {

    // The row "only files changed since" of the dialog being shown; its state is read when the dialog is accepted.
    // The action is one instance for the whole IDE and the row reaches the project through its panel, so the field
    // is emptied as soon as the dialog is over, accepted ([#analyze]) or not ([#canceled]).
    private @Nullable ChangedFilesChoice changedFilesChoice = null;

    public ProjectMetricsAction() {
        super(MetroBundle.messagePointer("ui.action.calculate-metrics"), MetroBundle.messagePointer("ui.element.project"));
    }

    // The platform would build "Specify Calculate Metrics... Scope" from the text of the menu item, ellipsis included
    @Override
    protected String getDialogTitle() {
        return MetroBundle.message("ui.scope.dialog-title");
    }

    // The platform would build the title of the scope section from its own text and the noun of this action,
    // "Proyecto Scope" with the plugin in Spanish and the IDE in English
    @Override
    public @NotNull BaseAnalysisActionDialog getAnalysisDialog(Project project, String title, String scopeTitle,
                                                               boolean rememberScope,
                                                               AnalysisUIOptions uiOptions,
                                                               List<? extends ModelScopeItem> items) {
        return super.getAnalysisDialog(project, title, scopeSectionTitle(), rememberScope, uiOptions, items);
    }

    static @NotNull @Nls String scopeSectionTitle() {
        return MetroBundle.message("ui.scope.section");
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        super.update(event);
        final Presentation presentation = event.getPresentation();
        presentation.setText(MetroBundle.message("action.StauMetro.CalculateMetrics.text"));
        presentation.setDescription(MetroBundle.message("action.StauMetro.CalculateMetrics.description"));
    }

    // The update of BaseAnalysisAction reads the files, the module and the PSI file of the context, which the platform
    // allows only off the EDT: on the EDT it logs an error that blames the plugin
    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    protected void analyze(@NotNull Project project, @NotNull AnalysisScope analysisScope) {
        // The row of the dialog that was just closed: the next dialog has its own
        final ChangedFilesChoice changedFiles = changedFilesChoice;
        changedFilesChoice = null;
        final MetricsProfile profile = MetricsProfileRepository.getInstance().getSelectedProfile(project);
        if (profile == null) {
            return;
        }
        final AnalysisScope scope = changedFiles != null && changedFiles.isSelected()
                ? new ChangedFilesScope(project, changedFiles.getReference(), analysisScope)
                : analysisScope;
        MetricsLauncher.launch(project, scope, profile, StauMetroConfig.getInstance().isShowOnlyWarnings());
    }

    // The platform calls it when the dialog is closed without accepting it, and never calls analyze() then. It cannot
    // be done with a disposer of the dialog: the dialog is disposed when it closes, before analyze() reads the row.
    @Override
    protected void canceled() {
        changedFilesChoice = null;
        super.canceled();
    }

    boolean holdsDialogState() {
        return changedFilesChoice != null;
    }

    // The profile, with its description and the button of the profiles dialog, the files changed since a branch or a
    // commit (in a project that uses Git) and the filter of the results go in the dialog of the scope
    @Override
    @Nullable
    protected JComponent getAdditionalActionSettings(@NotNull Project project, BaseAnalysisActionDialog dialog) {
        final JBCheckBox onlyWarnings = new JBCheckBox(
                UIUtil.removeMnemonic(MetroBundle.message("ui.scope.only-exceeding")),
                StauMetroConfig.getInstance().isShowOnlyWarnings());
        onlyWarnings.addActionListener(event ->
                StauMetroConfig.getInstance().setShowOnlyWarnings(onlyWarnings.isSelected()));
        changedFilesChoice = ChangedFilesChoice.create(project);
        final FormBuilder form = FormBuilder.createFormBuilder().addComponent(new ProfileSelectionPanel(project));
        if (changedFilesChoice != null) {
            form.addComponent(changedFilesChoice.getComponent());
        }
        return form.addComponent(onlyWarnings).getPanel();
    }
}
