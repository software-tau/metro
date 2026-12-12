package stau.metro.ui.profile;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWrapper;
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
import stau.metro.profile.ProfileTransfer;
import stau.metro.profile.ProjectProfiles;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.ExportedFiles;
import stau.metro.ui.help.DescriptionHyperlinkListener;
import stau.metro.ui.help.HelpPane;
import stau.metro.ui.thresholds.ThresholdEditorPanel;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// Edits the metrics profiles: the profile to edit, the tree of its metrics with a checkbox each, and, for the one
/// selected, its description and the editor of its thresholds. Several profiles can be edited before Apply or OK
/// saves them all; Cancel puts each back as it was last saved. A prebuilt profile is shown read-only.
///
/// The profiles of the three origins are listed together: prebuilt, IDE and those of the project of the dialog
/// ([stau.metro.profile.ProfileOrigin]). A new profile, a copy, or one imported from a file goes to the IDE or to the
/// project, and the profile shown can be exported to a file.
public final class MetricsConfigurationDialog extends DialogWrapper {

    @NonNls
    private static final String DIMENSION_KEY = "StauMetro.MetricsConfigurationDialog";
    @NonNls
    private static final String PROFILE_EXTENSION = "xml";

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
        session = new ProfileEditSession(repository, project);
        setTitle(MetroBundle.message("ui.profile.manage.title"));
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
        profiles = new ComboBox<>(new DefaultComboBoxModel<>(repository.getProfiles(project)));
        profiles.setRenderer(new ProfileListCellRenderer());
        // Its minimum width was that of its longest profile, the question of a prebuilt one, and it set the minimum
        // width of the dialog. The row stretches it to the width there is, and its popup still shows each profile whole
        profiles.setMinimumAndPreferredWidth(JBUI.scale(200));
        profiles.setSelectedItem(repository.getSelectedProfile(project));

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
        final JButton export = new JButton(UIUtil.removeMnemonic(MetroBundle.message("ui.profile.export-button")));
        export.setToolTipText(MetroBundle.message("ui.profile.export.hint"));
        export.addActionListener(event -> chooseFileAndExport());
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, JBUI.scale(6), 0));
        buttons.add(add);
        buttons.add(delete);
        buttons.add(export);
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
                    MetroBundle.message("ui.profile.manage.title"));
            updateButtons();
            return false;
        }
        session.applied();
        updateButtons();
        return true;
    }

    // A section for the IDE and, in a real project, one for the project: copying the profile shown into the other
    // section is how a profile moves between the IDE and the project
    private void showAddMenu(final Component invoker) {
        final DefaultActionGroup menu = new DefaultActionGroup();
        addSection(menu, null, "ui.profile.add.section.ide");
        final Project target = projectTarget();
        if (target != null) {
            addSection(menu, target, "ui.profile.add.section.project");
        }
        ActionManager.getInstance().createActionPopupMenu("StauMetro.ProfileAdd", menu).getComponent()
                .show(invoker, 0, invoker.getHeight());
    }

    private void addSection(final DefaultActionGroup menu, final @Nullable Project target,
                            final @NonNls String titleKey) {
        menu.addSeparator(MetroBundle.message(titleKey));
        menu.add(DumbAwareAction.create(MetroBundle.message("ui.profile.add-duplicate"),
                event -> addProfile(true, target)));
        menu.add(DumbAwareAction.create(MetroBundle.message("ui.profile.add-blank"),
                event -> addProfile(false, target)));
        menu.add(DumbAwareAction.create(MetroBundle.message("ui.profile.import"),
                event -> chooseFileAndImport(target)));
    }

    // The project of the dialog, if it can hold project profiles
    private @Nullable Project projectTarget() {
        return ProjectProfiles.isAvailable(project) ? project : null;
    }

    // A new profile, in the IDE or in the project: a copy of the one shown as it was last saved, or empty. It is
    // selected. A copy into the other origin is offered the name of its source
    private void addProfile(final boolean copy, final @Nullable Project target) {
        final MetricsProfile source = repository.getSelectedProfile(project);
        if (copy && source == null) {
            return;
        }
        final String suggested = copy ? source.getName() : MetroBundle.message("ui.profile.suggested-name");
        final String name = askName(suggested, target);
        if (name == null) {
            return;
        }
        try {
            added(copy ? repository.duplicateProfile(session.savedVersionOf(source), name, target)
                    : repository.createEmptyProfile(name, target));
        } catch (IOException | IllegalArgumentException e) {
            Messages.showErrorDialog(project, Objects.toString(e.getMessage(), e.toString()),
                    MetroBundle.message("ui.profile.create-failed-title"));
        }
    }

    private @Nullable String askName(final String suggested, final @Nullable Project target) {
        return Messages.showInputDialog(project, MetroBundle.message("ui.profile.create-dialog-prompt"),
                MetroBundle.message("ui.profile.create-dialog-title"), Messages.getQuestionIcon(),
                repository.generateNewProfileName(suggested, target), new ProfileNameValidator(repository, target));
    }

    private void added(final MetricsProfile created) {
        session.profileCreated(created);
        profiles.addItem(created);
        profiles.setSelectedItem(created);
    }

    private void chooseFileAndImport(final @Nullable Project target) {
        final FileChooserDescriptor descriptor = FileChooserDescriptorFactory.singleFile()
                .withTitle(MetroBundle.message("ui.profile.import.title"))
                .withExtensionFilter(MetroBundle.message("ui.profile.files"), PROFILE_EXTENSION);
        final VirtualFile selected = FileChooser.chooseFile(descriptor, getContentPanel(), project, null);
        if (selected != null) {
            importProfile(selected.toNioPath(), target);
        }
    }

    // Reads the profile of the file and adds it, in the IDE or in the project, under the name the user confirms
    void importProfile(final Path file, final @Nullable Project target) {
        final MetricsProfile read;
        try {
            read = ProfileTransfer.read(file, repository);
        } catch (ProfileTransfer.ImportException e) {
            Messages.showErrorDialog(project, importFailureMessage(file, e),
                    MetroBundle.message("ui.profile.import.title"));
            return;
        }
        final String name = askName(read.getName(), target);
        if (name == null) {
            return;
        }
        try {
            added(repository.duplicateProfile(read, name, target));
        } catch (IOException | IllegalArgumentException e) {
            Messages.showErrorDialog(project, Objects.toString(e.getMessage(), e.toString()),
                    MetroBundle.message("ui.profile.create-failed-title"));
        }
    }

    static String importFailureMessage(final Path file, final ProfileTransfer.ImportException e) {
        final String fileName = String.valueOf(file.getFileName());
        return switch (e.reason()) {
            case UNREADABLE -> MetroBundle.message("profile.import.unreadable", fileName,
                    e.getCause() == null ? "" : Objects.toString(e.getCause().getMessage(), e.getCause().toString()));
            case NOT_A_PROFILE -> MetroBundle.message("profile.import.not-a-profile", fileName);
            case NEWER_FORMAT -> MetroBundle.message("profile.import.newer-format", fileName, e.version(),
                    ProjectProfiles.FORMAT_VERSION);
        };
    }

    private void chooseFileAndExport() {
        final MetricsProfile profile = shownProfile();
        if (profile == null) {
            return;
        }
        final FileSaverDescriptor descriptor = new FileSaverDescriptor(MetroBundle.message("ui.profile.export.title"),
                MetroBundle.message("ui.profile.export.hint"), PROFILE_EXTENSION);
        final VirtualFileWrapper target = FileChooserFactory.getInstance()
                .createSaveFileDialog(descriptor, getContentPanel())
                .save((Path) null, profile.getName() + '.' + PROFILE_EXTENSION);
        if (target == null) {
            return;
        }
        @NonNls final String selected = target.getFile().getAbsolutePath();
        exportProfile(profile, Path.of(StringUtil.endsWithIgnoreCase(selected, '.' + PROFILE_EXTENSION)
                ? selected : selected + '.' + PROFILE_EXTENSION));
    }

    // Writes the profile as it was last saved, as a copy is made: the edits not yet applied are not exported
    void exportProfile(final MetricsProfile profile, final Path file) {
        try {
            ProfileTransfer.export(session.savedVersionOf(profile), file);
            ExportedFiles.refresh(file);
        } catch (IOException e) {
            Messages.showErrorDialog(project, MetroBundle.message("profile.export.failed", profile.getName(),
                    Objects.toString(e.getMessage(), e.toString())), MetroBundle.message("ui.profile.export.title"));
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
        // What was typed in the deleted profile, an invalid text included, is gone with it: it would block OK and Apply
        editor.discardInvalidValues(profile.getMetricInstances());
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
        addProfile(true, null);
    }

    @TestOnly
    void clickCopyProfileIntoProject() {
        addProfile(true, projectTarget());
    }

    @TestOnly
    void clickBlankProfileInProject() {
        addProfile(false, projectTarget());
    }

    @TestOnly
    boolean isApplyEnabled() {
        return applyAction.isEnabled();
    }
}
