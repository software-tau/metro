package stau.metro.ui.profile;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.catalog.AspectSelection;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.help.DescriptionHyperlinkListener;
import stau.metro.ui.help.HelpPane;
import stau.metro.ui.thresholds.ThresholdEditorPanel;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// Edits the metrics profiles: the profile to edit, the tree of its metrics with a checkbox each, and, for the one
/// selected, its description and the editor of its thresholds. Several profiles can be edited before Apply or OK
/// saves them all; Cancel puts each back as it was last saved. A prebuilt profile is shown read-only.
public final class MetricsConfigurationDialog extends DialogWrapper {

    @NonNls
    private static final String DIMENSION_KEY = "StauMetro.MetricsConfigurationDialog";

    private final @Nullable Project project;
    private final MetricsProfileRepository repository;
    private final ProfileEditSession session;
    private final Action applyAction = new DialogWrapperAction(MetroBundle.message("ui.dialog.confirm-changes")) {
        @Override
        protected void doAction(final ActionEvent e) {
            if (isEnabled()) {
                saveAll();
            }
        }
    };
    private final ToggleAction groupByAspect = new ToggleAction(MetroBundle.messagePointer("profile.tree.group.by.aspect"),
            AllIcons.Actions.GroupBy) {
        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public boolean isSelected(@NotNull final AnActionEvent event) {
            return StauMetroConfig.getInstance().isGroupMetricsByAspect();
        }

        @Override
        public void setSelected(@NotNull final AnActionEvent event, final boolean state) {
            StauMetroConfig.getInstance().setGroupMetricsByAspect(state);
            tree.rebuild(filterText, selectedInstance());
        }
    };
    private ComboBox<MetricsProfile> profiles;
    private JButton delete;
    private MetricTree tree;
    private JEditorPane description;
    private ThresholdEditorPanel editor;
    private String filterText = "";

    public MetricsConfigurationDialog(final Project project, final MetricsProfileRepository repository) {
        super(project, false);
        this.project = project;
        this.repository = repository;
        session = new ProfileEditSession(repository);
        setTitle(MetroBundle.message("ui.profile.manage"));
        init();
    }

    public static String saveFailureMessage(final String profileName, final IOException e) {
        return MetroBundle.message("profile.save.failed", profileName, Objects.toString(e.getMessage(), e.toString()));
    }

    @Override
    protected void doOKAction() {
        if (saveAll()) {
            super.doOKAction();
        }
    }

    @Override
    public void doCancelAction() {
        final List<MetricInstance> edited = new ArrayList<>();
        for (MetricsProfile profile : session.modifiedProfiles()) {
            edited.addAll(profile.getMetricInstances());
        }
        session.revert();
        editor.discardInvalidValues(edited);
        super.doCancelAction();
    }

    @NotNull
    @Override
    public Action[] createActions() {
        return new Action[]{getOKAction(), getCancelAction(), applyAction};
    }

    @Override
    @Nullable
    protected JComponent createCenterPanel() {
        profiles = new ComboBox<>(new DefaultComboBoxModel<>(repository.getProfiles()));
        profiles.setRenderer(new ProfileListCellRenderer());
        profiles.setSelectedItem(repository.getSelectedProfile());

        description = new JEditorPane();
        HelpPane.configure(description);
        description.addHyperlinkListener(new DescriptionHyperlinkListener());
        // No run here: the preview of the editor says so
        editor = new ThresholdEditorPanel(this::thresholdsEdited, null, getDisposable());
        tree = new MetricTree(this::shownProfile, new MetricTree.ToggleListener() {
            @Override
            public void metricToggled(@NotNull final MetricInstance instance) {
                edited();
                if (instance == selectedInstance()) {
                    showSelection();
                }
            }

            @Override
            public void groupToggled() {
                edited();
                showSelection();
            }
        });
        tree.addTreeSelectionListener(event -> showSelection());
        profiles.addActionListener(event -> profileChosen());

        final JBSplitter splitter = new JBSplitter(false, 0.45f);
        splitter.setFirstComponent(treePanel());
        splitter.setSecondComponent(detailsPanel());
        final JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.add(profileRow(), BorderLayout.NORTH);
        panel.add(splitter, BorderLayout.CENTER);
        panel.setPreferredSize(JBUI.size(900, 600));

        if (tree.getRowCount() > 0) {
            tree.setSelectionRow(0);
        }
        updateButtons();
        return panel;
    }

    private JComponent profileRow() {
        final JBLabel label = new JBLabel(UIUtil.removeMnemonic(MetroBundle.message("ui.profile.picker-label")));
        label.setLabelFor(profiles);
        final JButton add = new JButton(UIUtil.removeMnemonic(MetroBundle.message("ui.profile.add-button")));
        add.addActionListener(event -> showAddMenu(add));
        delete = new JButton(UIUtil.removeMnemonic(MetroBundle.message("ui.profile.remove-button")));
        delete.addActionListener(event -> deleteShownProfile());
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttons.add(add);
        buttons.add(delete);
        final JPanel row = new JPanel(new BorderLayout(JBUI.scale(6), 0));
        row.add(label, BorderLayout.WEST);
        row.add(profiles, BorderLayout.CENTER);
        row.add(buttons, BorderLayout.EAST);
        return row;
    }

    private JComponent treePanel() {
        final SearchTextField filter = new SearchTextField();
        filter.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull final DocumentEvent event) {
                applyFilter(filter.getText());
            }
        });
        final DefaultActionGroup group = new DefaultActionGroup();
        group.add(new TreeAction(MetroBundle.messagePointer("expand.all"), AllIcons.Actions.Expandall,
                () -> tree.expandGroups()));
        group.add(new TreeAction(MetroBundle.messagePointer("collapse.all"), AllIcons.Actions.Collapseall,
                () -> tree.collapseGroups()));
        group.add(groupByAspect);
        final ActionToolbar toolbar = ActionManager.getInstance().createActionToolbar("StauMetro.ProfileTree", group, true);
        toolbar.setTargetComponent(tree);
        final JPanel top = new JPanel(new BorderLayout(JBUI.scale(4), 0));
        top.add(filter, BorderLayout.CENTER);
        top.add(toolbar.getComponent(), BorderLayout.EAST);
        final JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(4)));
        panel.add(top, BorderLayout.NORTH);
        panel.add(ScrollPaneFactory.createScrollPane(tree), BorderLayout.CENTER);
        return panel;
    }

    private JComponent detailsPanel() {
        final JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.add(ScrollPaneFactory.createScrollPane(description), BorderLayout.CENTER);
        panel.add(editor, BorderLayout.SOUTH);
        return panel;
    }

    @Override
    @NonNls
    protected String getDimensionServiceKey() {
        return DIMENSION_KEY;
    }

    @Override
    @Nullable
    protected ValidationInfo doValidate() {
        return editor.validateThresholds(instance -> session.otherOwnerOf(instance, shownProfile()));
    }

    private @Nullable MetricsProfile shownProfile() {
        return (MetricsProfile) profiles.getSelectedItem();
    }

    private @Nullable MetricInstance selectedInstance() {
        final TreePath path = tree.getSelectionPath();
        return path != null && path.getLastPathComponent() instanceof MetricTreeNode node
                && node.getUserObject() instanceof MetricInstance instance ? instance : null;
    }

    // The tree, the description and the editor follow the profile chosen
    private void profileChosen() {
        final MetricsProfile profile = shownProfile();
        if (profile != null) {
            repository.setSelectedProfile(profile);
        }
        tree.rebindToProfile();
        showSelection();
        updateButtons();
    }

    // What the node selected in the tree shows: the help of a metric or of a group, and the thresholds of a metric
    private void showSelection() {
        final TreePath path = tree.getSelectionPath();
        final Object selected = path == null ? null : ((MetricTreeNode) path.getLastPathComponent()).getUserObject();
        if (selected instanceof MetricInstance instance) {
            HelpPane.loadDescription(instance.getMetric(), description);
            final MetricsProfile profile = shownProfile();
            editor.setMetricInstance(instance, profile != null && !profile.isPrebuilt() && instance.isEnabled());
        } else {
            if (selected instanceof MetricTreeGroup group) {
                showGroup(group);
            } else {
                HelpPane.clear(description);
            }
            editor.setMetricInstance(null, false);
        }
    }

    private void showGroup(final MetricTreeGroup group) {
        final AspectSelection selection = group.aspect();
        final String text = selection == null || selection.aspect() == null ? "" : selection.aspect().description();
        description.setText("<html><body><h2>" + StringUtil.escapeXmlEntities(group.label()) + "</h2><p>"
                + StringUtil.escapeXmlEntities(text) + "</p></body></html>");
        description.setCaretPosition(0);
    }

    private void applyFilter(final String filter) {
        filterText = filter;
        tree.rebuild(filterText, selectedInstance());
    }

    private void thresholdsEdited() {
        edited();
    }

    private void edited() {
        session.markModified(shownProfile());
        updateButtons();
    }

    private void updateButtons() {
        applyAction.setEnabled(session.hasModifications());
        final MetricsProfile profile = shownProfile();
        delete.setEnabled(profile != null && !profile.isPrebuilt());
    }

    // Validates and saves the edited profiles; false, with the reason shown, when they were not saved
    private boolean saveAll() {
        if (doValidate() != null) {
            return false;
        }
        final ProfileEditSession.SaveFailure failure = session.saveModified();
        if (failure != null) {
            Messages.showErrorDialog(project, saveFailureMessage(failure.profile().getName(), failure.cause()),
                    MetroBundle.message("ui.profile.manage"));
            updateButtons();
            return false;
        }
        session.applied();
        updateButtons();
        return true;
    }

    private void showAddMenu(final Component invoker) {
        final DefaultActionGroup menu = new DefaultActionGroup();
        menu.add(DumbAwareAction.create(MetroBundle.message("ui.profile.add-duplicate"), event -> addProfile(true)));
        menu.add(DumbAwareAction.create(MetroBundle.message("ui.profile.add-blank"), event -> addProfile(false)));
        ActionManager.getInstance().createActionPopupMenu("StauMetro.ProfileAdd", menu).getComponent()
                .show(invoker, 0, invoker.getHeight());
    }

    // A new profile, a copy of the one shown as it was last saved or empty, which is selected
    private void addProfile(final boolean copy) {
        final MetricsProfile source = repository.getSelectedProfile();
        if (copy && source == null) {
            return;
        }
        final String name = Messages.showInputDialog(project, MetroBundle.message("ui.profile.create-dialog-prompt"),
                MetroBundle.message("ui.profile.create-dialog-title"), Messages.getQuestionIcon(),
                repository.generateNewProfileName(), new ProfileNameValidator(repository));
        if (name == null) {
            return;
        }
        try {
            final MetricsProfile created = copy ? repository.duplicateProfile(session.savedVersionOf(source), name)
                    : repository.createEmptyProfile(name);
            session.profileCreated(created);
            profiles.addItem(created);
            profiles.setSelectedItem(created);
        } catch (IOException | IllegalArgumentException e) {
            Messages.showErrorDialog(project, Objects.toString(e.getMessage(), e.toString()),
                    MetroBundle.message("ui.profile.create-failed-title"));
        }
    }

    private void deleteShownProfile() {
        final MetricsProfile profile = shownProfile();
        if (profile == null || profile.isPrebuilt()) {
            return;
        }
        if (Messages.showYesNoDialog(project, MetroBundle.message("profile.delete.confirm", profile.getName()),
                MetroBundle.message("profile.delete.title"), Messages.getQuestionIcon()) != Messages.YES) {
            return;
        }
        try {
            repository.deleteProfile(profile);
        } catch (IOException e) {
            Messages.showErrorDialog(project, MetroBundle.message("profile.delete.failed", profile.getName(),
                    Objects.toString(e.getMessage(), e.toString())), MetroBundle.message("profile.delete.title"));
            return;
        }
        session.profileDeleted(profile);
        // Another profile is shown in its place: choosing it binds the tree and the editor to it
        ((DefaultComboBoxModel<MetricsProfile>) profiles.getModel()).removeElement(profile);
    }

    private static final class TreeAction extends DumbAwareAction {

        private final Runnable action;

        TreeAction(final java.util.function.Supplier<String> text, final Icon icon, final Runnable action) {
            super(text, text, icon);
            this.action = action;
        }

        @Override
        public @NotNull ActionUpdateThread getActionUpdateThread() {
            return ActionUpdateThread.EDT;
        }

        @Override
        public void actionPerformed(@NotNull final AnActionEvent event) {
            action.run();
        }
    }

    @TestOnly
    JComboBox<MetricsProfile> profilesDropdown() {
        return profiles;
    }

    @TestOnly
    MetricTree metricsTree() {
        return tree;
    }

    @TestOnly
    JButton deleteButton() {
        return delete;
    }

    @TestOnly
    ThresholdEditorPanel thresholdEditor() {
        return editor;
    }

    @TestOnly
    ToggleAction groupByAspectAction() {
        return groupByAspect;
    }

    @TestOnly
    JEditorPane descriptionPane() {
        return description;
    }

    @TestOnly
    void filterTree(final String filter) {
        applyFilter(filter);
    }

    @TestOnly
    void clickApply() {
        applyAction.actionPerformed(new ActionEvent(this, ActionEvent.ACTION_PERFORMED, ""));
    }

    @TestOnly
    void clickCopyProfile() {
        addProfile(true);
    }

    @TestOnly
    boolean isApplyEnabled() {
        return applyAction.isEnabled();
    }
}
