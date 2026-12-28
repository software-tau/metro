package stau.metro.ui.profile;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.ActionToolbar;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.ToggleAction;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.fileChooser.FileChooserFactory;
import com.intellij.openapi.fileChooser.FileSaverDescriptor;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.DumbAwareAction;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.util.ThrowableComputable;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileWrapper;
import com.intellij.openapi.wm.IdeFocusManager;
import com.intellij.ui.DocumentAdapter;
import com.intellij.ui.JBSplitter;
import com.intellij.ui.ScrollPaneFactory;
import com.intellij.ui.SearchTextField;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.catalog.AspectSelection;
import stau.metro.core.Metric;
import stau.metro.help.MetricHelpRenderer;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProfileOrigin;
import stau.metro.profile.ProfileProblem;
import stau.metro.profile.ProfileTransfer;
import stau.metro.profile.ProjectProfiles;
import stau.metro.settings.SharedFiles;
import stau.metro.settings.StauMetroConfig;
import stau.metro.ui.ExportedFiles;
import stau.metro.ui.UserHelp;
import stau.metro.ui.WrappingLabel;
import stau.metro.ui.help.DescriptionHyperlinkListener;
import stau.metro.ui.help.HelpEditorPane;
import stau.metro.ui.help.HelpPane;
import stau.metro.ui.thresholds.ThresholdEditorPanel;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.tree.TreePath;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/// Edits the metrics profiles: the profile to edit, the tree of its metrics with a checkbox each, and, for the one
/// selected, its description and the editor of its thresholds. Several profiles can be edited before Apply or OK
/// saves them all; Cancel puts each back as it was last saved. A prebuilt profile is shown read-only.
///
/// The description is that of what was chosen last: a node of the tree or, when the dialog opens and when a profile is
/// chosen, the profile, if it is a prebuilt one (the others have no description). The description of a metric gives
/// the thresholds it has in the profile shown, and follows them as they are edited.
///
/// The profiles of the three origins are listed together: prebuilt, IDE and those of the project of the dialog
/// ([stau.metro.profile.ProfileOrigin]). A new profile, a copy, or one imported from a file goes to the IDE or to the
/// project, and the profile shown can be exported to a file.
public final class MetricsConfigurationDialog extends DialogWrapper {

    private static final Logger LOG = Logger.getInstance(MetricsConfigurationDialog.class);
    @NonNls
    private static final String DIMENSION_KEY = "StauMetro.MetricsConfigurationDialog";
    @NonNls
    private static final String PROFILE_EXTENSION = "xml";
    // The mistakes of a file that a note names; the rest are counted
    private static final int MAX_NAMED = 3;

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
            AllIcons.Actions.GroupByPackage) {   // GroupBy is an eye, which the results use for the accepted ones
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
            rebuildTree();
        }
    };
    private ComboBox<MetricsProfile> profiles;
    // Under the list of profiles, what the kind of the profile shown means and the mistakes of its file
    private final JPanel originNote = new JPanel(new BorderLayout(JBUI.scale(6), JBUI.scale(4)));
    private @Nullable ProfileOrigin originNoted;
    private @Nullable String mistakesNoted;
    // Under the tree, cut rather than setting how narrow the tree can be. A profile enables a few of the hundreds of
    // metrics, and without it they are to be looked for in every group
    private final JBCheckBox onlyEnabled = new JBCheckBox() {
        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, super.getMinimumSize().height);
        }
    };
    private JButton delete;
    private SearchTextField filter;
    private MetricTree tree;
    private JEditorPane description;
    private ThresholdEditorPanel editor;
    private String filterText = "";
    // The description is that of the profile, not of the node selected in the tree
    private boolean profileDescribed = false;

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
        return new Action[]{getOKAction(), getCancelAction(), applyAction, getHelpAction()};
    }

    @Override
    @NonNls
    protected String getHelpId() {
        return UserHelp.PROFILES;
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

        description = new HelpEditorPane();
        HelpPane.configureWithMargin(description);
        description.addHyperlinkListener(new DescriptionHyperlinkListener(this::showLinked));
        // No run here: the preview of the editor says so
        editor = new ThresholdEditorPanel(this::thresholdsEdited, null, getDisposable());
        editor.setLockedReason(this::uncheckedReason);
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
        // Back in the tree, the description is again that of its node, also when it is the one selected already
        tree.addFocusListener(new FocusAdapter() {
            @Override
            public void focusGained(final FocusEvent event) {
                describeSelection();
            }
        });
        profiles.addActionListener(event -> profileChosen());

        final JBSplitter splitter = new JBSplitter(false, 0.45f);
        splitter.setFirstComponent(treePanel());
        splitter.setSecondComponent(detailsPanel());
        final JPanel panel = new JPanel(new BorderLayout(0, JBUI.scale(8)));
        panel.add(profileRow(), BorderLayout.NORTH);
        panel.add(splitter, BorderLayout.CENTER);
        panel.setPreferredSize(JBUI.size(1040, 600));   // the names of the metrics in Spanish fit in the tree

        if (tree.getRowCount() > 0) {
            tree.setSelectionRow(0);
        }
        describeProfile();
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
        final JPanel row = new JPanel(new BorderLayout(JBUI.scale(6), JBUI.scale(4)));
        row.add(label, BorderLayout.WEST);
        row.add(profiles, BorderLayout.CENTER);
        row.add(buttons, BorderLayout.EAST);
        row.add(originNote, BorderLayout.SOUTH);
        return row;
    }

    // Why nothing of a prebuilt profile can be changed, with the way out, or where one of the user is and who sees it,
    // and then what its file has and is not read
    private void showOriginNote(final @Nullable MetricsProfile profile) {
        final ProfileOrigin origin = profile == null ? null : profile.getOrigin();
        final String mistakes = profile == null ? null : mistakesIn(profile);
        if (origin == originNoted && Objects.equals(mistakes, mistakesNoted)) {
            return;
        }
        originNoted = origin;
        mistakesNoted = mistakes;
        originNote.removeAll();
        if (origin == ProfileOrigin.PREBUILT) {
            final JBLabel readOnly = new JBLabel(MetroBundle.message("profile.note.prebuilt"));
            readOnly.setForeground(UIUtil.getContextHelpForeground());
            originNote.add(readOnly, BorderLayout.WEST);
            final ActionLink duplicate = new ActionLink();
            duplicate.setText(MetroBundle.message("profile.note.prebuilt.duplicate"));
            duplicate.addActionListener(event -> addProfile(true, null));
            originNote.add(duplicate, BorderLayout.CENTER);
        } else if (origin != null) {
            final WrappingLabel note = new WrappingLabel(originText(origin == ProfileOrigin.PROJECT), false);
            note.setForeground(UIUtil.getContextHelpForeground());
            originNote.add(note, BorderLayout.CENTER);
        }
        if (mistakes != null) {
            final JBLabel icon = new JBLabel(AllIcons.General.Warning);
            icon.setVerticalAlignment(SwingConstants.TOP);
            final JPanel warning = new JPanel(new BorderLayout(JBUI.scale(4), 0));
            warning.add(icon, BorderLayout.WEST);
            warning.add(new WrappingLabel(MetroBundle.message("profile.note.mistakes", mistakes), false),
                    BorderLayout.CENTER);
            originNote.add(warning, BorderLayout.SOUTH);
        }
        originNote.revalidate();
        originNote.repaint();
    }

    // What the file of the profile has and is not read, as a threshold that is not a number, which the CI command
    // refuses; null if there is none. Not a metric that is not known, which a profile written by the IDE has while a
    // plugin is not loaded, nor one without the attribute that enables it, which the tree shows: it is not checked
    private static @Nullable @Nls String mistakesIn(final MetricsProfile profile) {
        final List<String> mistakes = profile.getProblems().stream()
                .filter(problem -> problem.kind() == ProfileProblem.Kind.INVALID_VALUE
                        || problem.kind() == ProfileProblem.Kind.UNKNOWN_ATTRIBUTE)
                .map(ProfileProblem::text).toList();
        if (mistakes.isEmpty()) {
            return null;
        }
        final String named = String.join("; ", mistakes.subList(0, Math.min(mistakes.size(), MAX_NAMED)));
        return mistakes.size() <= MAX_NAMED ? named
                : named + MetroBundle.message("snapshot.reading.and-more", mistakes.size() - MAX_NAMED);
    }

    private String originText(final boolean inProject) {
        return inProject
                ? MetroBundle.message("profile.note.project", SharedFiles.pathOf(project, ProjectProfiles.FILE_NAME))
                : MetroBundle.message("profile.note.ide");
    }

    // The editor of a metric that is not checked is off, also in a profile that can be edited
    private @Nullable String uncheckedReason(final MetricInstance instance) {
        final MetricsProfile profile = shownProfile();
        return profile == null || profile.isPrebuilt() || instance.isEnabled() ? null
                : MetroBundle.message("threshold.editor.metric.unchecked");
    }

    private JComponent treePanel() {
        filter = new SearchTextField();
        filter.addDocumentListener(new DocumentAdapter() {
            @Override
            protected void textChanged(@NotNull final DocumentEvent event) {
                applyFilter(filter.getText());
            }
        });
        filter.getTextEditor().getEmptyText().setText(MetroBundle.message("profile.tree.filter.empty"));
        filter.getTextEditor().getAccessibleContext()
                .setAccessibleName(MetroBundle.message("profile.tree.filter.accessible"));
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
        onlyEnabled.addActionListener(event -> rebuildTree());
        panel.add(onlyEnabled, BorderLayout.SOUTH);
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
        // first the profile shown, the one the user has at hand
        final ValidationInfo shown = validateShownProfile();
        return shown != null ? shown : editor.validateThresholds(this::otherOwnerOf);
    }

    private @Nullable ValidationInfo validateShownProfile() {
        return editor.validateShownProfile(this::otherOwnerOf);
    }

    private @Nullable String otherOwnerOf(final MetricInstance instance) {
        return session.otherOwnerOf(instance, shownProfile());
    }

    // What the platform does with a mistake only when OK is pressed: goes to its value, shows it and looks at the
    // values again until they are right. False if there is no mistake
    private boolean showMistake(final @Nullable ValidationInfo mistake) {
        if (mistake == null) {
            return false;
        }
        if (mistake.component != null) {
            IdeFocusManager.getInstance(project).requestFocus(mistake.component, true);
        }
        updateErrorInfo(List.of(mistake));
        startTrackingValidation();
        return true;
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
        if (onlyEnabled.isSelected()) {
            rebuildTree();
        }
        tree.rebindToProfile();
        showSelection();
        describeProfile();
        updateButtons();
    }

    // The description of the profile shown, in place of that of the node selected, which stays selected with its
    // thresholds in the editor; a profile that is not prebuilt has none, and the description stays that of the node
    private void describeProfile() {
        final MetricsProfile profile = shownProfile();
        final String help = profile == null ? "" : MetricHelpRenderer.profileHelp(profile);
        if (!help.isEmpty()) {
            HelpPane.show(help, description);
            profileDescribed = true;
        }
    }

    // The description of the node selected, once that of the profile was shown in its place
    private void describeSelection() {
        if (profileDescribed) {
            showSelection();
        }
    }

    // What the node selected in the tree shows: the help of a metric or of a group, and the thresholds of a metric
    private void showSelection() {
        profileDescribed = false;
        final TreePath path = tree.getSelectionPath();
        final Object selected = path == null ? null : ((MetricTreeNode) path.getLastPathComponent()).getUserObject();
        if (selected instanceof MetricInstance instance) {
            // the instance is that of the profile shown: its help gives the thresholds in force there
            HelpPane.loadDescription(instance, null, description);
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

    private void rebuildTree() {
        tree.rebuild(filterText, onlyEnabled.isSelected(), selectedInstance());
    }

    private void applyFilter(final String text) {
        filterText = text;
        rebuildTree();
    }

    // The help of the metric says its thresholds in force: it follows them, where the reader was in it
    private void thresholdsEdited() {
        edited();
        final MetricInstance instance = selectedInstance();
        if (instance == null) {
            return;
        }
        if (profileDescribed) {
            profileDescribed = false;
            HelpPane.loadDescription(instance, null, description);
        } else {
            HelpPane.reloadDescription(instance, null, description);
        }
    }

    // A link of a description to another metric: its node is selected, which shows its description, and what
    // hides the node, the filter or only the enabled ones, is taken away. Nothing for a metric that the profile shown does not have
    private void showLinked(final Metric metric) {
        boolean selected = tree.select(metric);
        final MetricsProfile profile = shownProfile();
        if (!selected && (!filterText.isEmpty() || onlyEnabled.isSelected()) && profile != null
                && profile.getMetricInstance(metric) != null) {
            onlyEnabled.setSelected(false);
            // builds the tree too, but only if it had a text
            filter.setText("");
            rebuildTree();
            selected = tree.select(metric);
        }
        if (selected) {
            // also when it was selected already, as from the description of the profile
            describeSelection();
        } else {
            LOG.debug("No node for the metric of a link: " + metric.getId());
        }
    }

    private void edited() {
        session.markModified(shownProfile());
        updateButtons();
    }

    private void updateButtons() {
        applyAction.setEnabled(session.hasModifications());
        final MetricsProfile profile = shownProfile();
        delete.setEnabled(profile != null && !profile.isPrebuilt());
        showOriginNote(profile);
        // Of the whole profile, whatever the filter of the tree hides
        final List<MetricInstance> metrics = profile == null ? List.of() : profile.getMetricInstances();
        onlyEnabled.setText(MetroBundle.message("profile.tree.enabled",
                NumberTexts.formatCount(metrics.stream().filter(MetricInstance::isEnabled).count()),
                NumberTexts.formatCount(metrics.size())));
    }

    // Validates and saves the edited profiles; false, with the reason shown, when they were not saved
    private boolean saveAll() {
        if (showMistake(doValidate())) {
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

    // A new profile, in the IDE or in the project: a copy of the one shown, or empty. It is selected. The copy is of
    // what is seen, with the edits not yet applied, which stay pending in the original; so a value of it that is not
    // valid has to be corrected first. A copy into the other origin is offered the name of its source
    private void addProfile(final boolean copy, final @Nullable Project target) {
        final MetricsProfile source = repository.getSelectedProfile(project);
        if (copy && (source == null || showMistake(validateShownProfile()))) {
            return;
        }
        final String name = askName(copy ? repository.generateCopyName(source.getName(), target)
                : repository.generateNewProfileName(MetroBundle.message("ui.profile.suggested-name"), target), target,
                null);
        if (name == null) {
            return;
        }
        try {
            added(copy ? repository.duplicateProfile(source, name, target)
                    : repository.createEmptyProfile(name, target));
        } catch (IOException | IllegalArgumentException e) {
            Messages.showErrorDialog(project, Objects.toString(e.getMessage(), e.toString()),
                    MetroBundle.message("ui.profile.create-failed-title"));
        }
    }

    // The notice, if there is one, goes before the rest
    private @Nullable String askName(final String suggested, final @Nullable Project target,
                                     final @Nullable @Nls String notice) {
        return Messages.showInputDialog(project, (notice == null ? "" : notice + "\n\n")
                        + originText(target != null) + "\n\n" + MetroBundle.message("ui.profile.create-dialog-prompt"),
                MetroBundle.message("ui.profile.create-dialog-title"), Messages.getQuestionIcon(),
                suggested, new ProfileNameValidator(repository, target));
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
        // the copy that is saved does not have them
        final String mistakes = mistakesIn(read);
        final String name = askName(repository.generateNewProfileName(read.getName(), target), target,
                mistakes == null ? null : MetroBundle.message("profile.import.mistakes", mistakes));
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
        if (profile == null || showMistake(validateShownProfile())) {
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

    // Writes the profile as it is shown, as a copy is made: with the edits not yet applied. Writing the file and
    // finding it in the VFS are slow operations, which the platform does not allow in the EDT; the progress is modal,
    // so nobody edits the profile meanwhile
    void exportProfile(final MetricsProfile profile, final Path file) {
        try {
            ProgressManager.getInstance().runProcessWithProgressSynchronously(
                    (ThrowableComputable<Void, IOException>) () -> {
                        ProfileTransfer.export(profile, file);
                        ExportedFiles.refresh(file);
                        return null;
                    }, MetroBundle.message("profile.export.progress"), false, project);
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
    JPanel originNote() {
        return originNote;
    }

    @TestOnly
    JBCheckBox onlyEnabledBox() {
        return onlyEnabled;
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
    void filterTree(final String text) {
        filter.setText(text);
    }

    @TestOnly
    String filterText() {
        return filter.getText();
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
    void clickExport() {
        chooseFileAndExport();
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
