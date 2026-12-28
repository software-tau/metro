package stau.metro.ui.ci;

import com.intellij.diff.DiffContentFactory;
import com.intellij.diff.DiffDialogHints;
import com.intellij.diff.DiffManager;
import com.intellij.diff.requests.SimpleDiffRequest;
import com.intellij.icons.AllIcons;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.fileTypes.FileTypeManager;
import com.intellij.openapi.help.HelpManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.ui.EditorTextField;
import com.intellij.ui.JBColor;
import com.intellij.ui.components.ActionLink;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBList;
import com.intellij.ui.components.JBRadioButton;
import com.intellij.util.PathUtil;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.ci.CiJob;
import stau.metro.ci.CiProject;
import stau.metro.ci.CiProvider;
import stau.metro.ci.CiTarget;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;
import stau.metro.run.PluginVersion;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.RunSettings;
import stau.metro.settings.SharedFiles;
import stau.metro.sharing.IgnoreRule;
import stau.metro.sharing.SharedFilesCheck.Ignored;
import stau.metro.ui.UserHelp;
import stau.metro.ui.WrappingLabel;
import stau.metro.ui.profile.ProfileListCellRenderer;

import javax.swing.Action;
import javax.swing.ButtonGroup;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.event.ActionListener;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

/// Asks how the project is measured in continuous integration, with the file that comes out of it next to the choices,
/// and with what else the job needs from the project: a baseline, so that it does not fail with what the code already
/// has, a profile and the measurement options that it can see, and that Git does not ignore any of them. Each of these
/// shows only when the project lacks it, checked, and everything is done when the dialog is accepted ([CiSetup]).
///
/// The preview is the file as it will be. When there is one with the same name, it is only replaced if it is of this
/// plugin ([CiTarget]), and then the dialog says so, shows the difference and names its button after it.
public final class SetUpCiDialog extends DialogWrapper {

    private static final int CHOICES_WIDTH = 400;
    private static final int PREVIEW_WIDTH = 744;
    private static final int HEIGHT = 540;
    // Where the text of a check box starts
    private static final int NOTE_INDENT = 24;

    private final Project project;
    private final CiProject facts;
    private final boolean withoutBaseline;
    private final @Nullable Results results;
    private final boolean ownOptions;

    private final Map<CiProvider, JBRadioButton> providers = new EnumMap<>(CiProvider.class);
    private final ComboBox<MetricsProfile> profiles;
    private final Note profileNote = new Note(0);
    private final JBCheckBox warnings = new JBCheckBox(MetroBundle.message("ci.warnings"), false);
    private final JBCheckBox changedFiles = new JBCheckBox();
    private final Map<CiProvider, JBCheckBox> publish = new EnumMap<>(CiProvider.class);
    private final Note publishNote = new Note(NOTE_INDENT);
    private final JBCheckBox baseline = new JBCheckBox(MetroBundle.message("ci.baseline"), true);
    private final Note baselineNote = new Note(NOTE_INDENT);
    private final JBCheckBox options = new JBCheckBox(MetroBundle.message("ci.options"), true);
    private final JBCheckBox stopIgnoring = new JBCheckBox("", true);
    private final Note stopIgnoringNote = new Note(NOTE_INDENT);
    private final Note ignoredNote = new Note(0);
    private final ActionLink howToShare = new ActionLink(MetroBundle.message("sharing.how.action"),
            (ActionListener) event -> HelpManager.getInstance().invokeHelp(UserHelp.SHARED_FILES));
    private final JBLabel fileLabel = new JBLabel();
    private final ActionLink compare = new ActionLink(MetroBundle.message("ci.file.compare"),
            (ActionListener) event -> showChanges());
    private final Note otherNote = new Note(0);
    private final EditorTextField preview;

    /// What to do when the dialog is accepted.
    ///
    /// @param provider     the service
    /// @param target       where the file goes
    /// @param text         its text
    /// @param profile      the profile chosen
    /// @param copyName     the name of the copy of the profile to save in the project, `null` if it needs none
    /// @param baseline     whether to measure the project and create its baseline
    /// @param shareOptions whether to share the measurement options of the IDE with the project
    /// @param stopIgnoring the files in `.idea` that Git has to stop ignoring
    /// @param told         the ones that the dialog said that Git ignores
    public record Choices(@NotNull CiProvider provider, @NotNull CiTarget target, @NotNull @NonNls String text,
                          @NotNull MetricsProfile profile, @Nullable String copyName, boolean baseline,
                          boolean shareOptions, @NotNull List<@NonNls String> stopIgnoring,
                          @NotNull List<@NonNls String> told) {
    }

    /// The results that the dialog is opened from: the job has to agree with them.
    ///
    /// @param profile  their profile, which the dialog proposes
    /// @param errors   how many of their elements are beyond an error threshold and not accepted by the project
    /// @param hotSpots the same, with those beyond a warning threshold
    public record Results(@NotNull MetricsProfile profile, int errors, int hotSpots) {
    }

    /// @param results the results that the user looks at, `null` without any
    public SetUpCiDialog(@NotNull Project project, @NotNull CiProject facts, @Nullable Results results) {
        super(project, true);
        this.project = project;
        this.facts = facts;
        this.results = results;
        withoutBaseline = ProjectBaseline.isWritable(project)
                && ProjectBaseline.getInstance(project).getAcceptances().isEmpty();
        ownOptions = ProjectRunSettings.isAvailable(project) && ProjectRunSettings.sharedOf(project) == null
                && !ProjectRunSettings.getInstance(project).isReadOnly()
                && !RunSettings.ide().equals(RunSettings.DEFAULT);

        final CiProvider guessed = facts.provider() == null ? CiProvider.GITHUB : facts.provider();
        final ButtonGroup group = new ButtonGroup();
        for (final CiProvider provider : CiProvider.values()) {
            final JBRadioButton button = new JBRadioButton(provider.displayName(), provider == guessed);
            button.addActionListener(event -> refresh());
            group.add(button);
            providers.put(provider, button);
        }
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        profiles = new ProfileComboBox(repository.getProfiles(project));
        profiles.setSelectedItem(repository.getSelectedProfile(project));
        if (results != null) {
            // nothing changes if the profile is not in the list any more
            profiles.setSelectedItem(results.profile());
        }
        // Code Quality is in every plan of GitLab; code scanning needs a public repository or a paid product
        publish.put(CiProvider.GITHUB, new JBCheckBox(MetroBundle.message("ci.publish.github"), false));
        publish.put(CiProvider.GITLAB, new JBCheckBox(MetroBundle.message("ci.publish.gitlab"), true));
        profiles.addActionListener(event -> refresh());
        for (final JBCheckBox box : List.of(warnings, changedFiles, baseline, options, publish.get(CiProvider.GITHUB),
                publish.get(CiProvider.GITLAB))) {
            box.addActionListener(event -> refresh());
        }
        final FileType yaml = FileTypeManager.getInstance().getFileTypeByFileName("metrics.yml");
        preview = new EditorTextField("", project, yaml);
        preview.setOneLineMode(false);
        preview.setViewer(true);
        // The one of the code, not the one of the text fields
        preview.setFontInheritedFromLAF(false);
        preview.addSettingsProvider(SetUpCiDialog::configure);
        preview.getAccessibleContext().setAccessibleName(MetroBundle.message("ci.preview.name"));
        setTitle(MetroBundle.message("ci.title"));
        init();
        refresh();
        initValidation();
    }

    /// The profiles, as wide as the choices and not as its longest one. Closed, it has room only for the name, which is
    /// the one of the file; the list has the question that each one answers too, and is as wide as it needs.
    private static final class ProfileComboBox extends ComboBox<MetricsProfile> {

        // The borders of the list and its scroll bar
        private static final int AROUND_LIST = 24;

        private ProfileComboBox(@NotNull MetricsProfile @NotNull [] profiles) {
            super(profiles);
            setUsePreferredSizeAsMinimum(false);
            setRenderer(new ProfileListCellRenderer(false));
        }

        @Override
        public int getMinimumPopupWidth() {
            final JList<MetricsProfile> list = new JBList<>(getModel());
            final int widest = IntStream.range(0, getItemCount()).map(index -> getRenderer()
                    .getListCellRendererComponent(list, getItemAt(index), index, false, false)
                    .getPreferredSize().width).max().orElse(0);
            return Math.max(super.getMinimumPopupWidth(), widest + JBUI.scale(AROUND_LIST));
        }
    }

    private static void configure(EditorEx editor) {
        editor.setVerticalScrollbarVisible(true);
        editor.setHorizontalScrollbarVisible(true);
        editor.setBorder(JBUI.Borders.empty());
        editor.getSettings().setUseSoftWraps(false);
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        final JPanel services = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
        providers.values().forEach(services::add);
        providers.get(CiProvider.GITLAB).setBorder(JBUI.Borders.emptyLeft(16));
        // A screen reader says a button without the label of its group
        providers.values().forEach(button -> button.getAccessibleContext()
                .setAccessibleDescription(MetroBundle.message("ci.provider.label")));
        ignoredNote.setIcon(AllIcons.General.Warning);
        final JBLabel profileLabel = new JBLabel(MetroBundle.message("ci.profile"));
        profileLabel.setLabelFor(profiles);
        final JPanel profileRow = new JPanel(new BorderLayout());
        profileRow.add(profiles, BorderLayout.CENTER);
        final FormBuilder form = FormBuilder.createFormBuilder()
                .addLabeledComponent(new JBLabel(MetroBundle.message("ci.provider.label")), services)
                .addLabeledComponent(profileLabel, profileRow)
                .addComponent(profileNote)
                .addVerticalGap(JBUI.scale(8))
                .addComponent(warnings)
                .addComponent(changedFiles)
                .addComponent(publish.get(CiProvider.GITHUB))
                .addComponent(publish.get(CiProvider.GITLAB))
                .addComponent(publishNote)
                .addVerticalGap(JBUI.scale(8));
        if (ProjectBaseline.isWritable(project)) {
            // Accepting more in a project that accepts something already is not to be done without asking for it
            baseline.setSelected(withoutBaseline);
            form.addComponent(baseline).addComponent(baselineNote).addVerticalGap(JBUI.scale(4));
        }
        if (ownOptions) {
            final Note note = new Note(NOTE_INDENT);
            note.say(MetroBundle.message("ci.options.note"));
            form.addComponent(options).addComponent(note).addVerticalGap(JBUI.scale(4));
        }
        form.addComponent(stopIgnoring)
                .addComponent(stopIgnoringNote)
                .addComponent(ignoredNote)
                .addComponent(howToShare);

        final JPanel choices = new JPanel(new BorderLayout());
        choices.add(form.getPanel(), BorderLayout.NORTH);
        choices.setPreferredSize(JBUI.size(CHOICES_WIDTH, HEIGHT));

        final JPanel file = new JPanel(new BorderLayout(JBUI.scale(8), 0));
        file.add(fileLabel, BorderLayout.CENTER);
        file.add(compare, BorderLayout.EAST);
        file.add(otherNote, BorderLayout.SOUTH);
        final JPanel result = new JPanel(new BorderLayout(0, JBUI.scale(6)));
        result.add(file, BorderLayout.NORTH);
        result.add(framed(preview), BorderLayout.CENTER);
        result.setPreferredSize(JBUI.size(PREVIEW_WIDTH, HEIGHT));

        final JPanel panel = new JPanel(new BorderLayout(JBUI.scale(20), 0));
        panel.add(choices, BorderLayout.WEST);
        panel.add(result, BorderLayout.CENTER);
        return panel;
    }

    // An editor has no margin of its own, so the text would touch the line around it
    private static JComponent framed(EditorTextField editor) {
        final JPanel frame = new JPanel(new BorderLayout());
        frame.setBackground(EditorColorsManager.getInstance().getGlobalScheme().getDefaultBackground());
        frame.setBorder(JBUI.Borders.compound(JBUI.Borders.customLine(JBColor.border()),
                JBUI.Borders.empty(4, 8, 0, 0)));
        frame.add(editor, BorderLayout.CENTER);
        return frame;
    }

    // Everything that depends on a choice, the file first
    private void refresh() {
        final Choices choices = choices();
        final CiProvider provider = choices.provider();
        final CiTarget target = choices.target();

        changedFiles.setText(MetroBundle.message(
                provider == CiProvider.GITHUB ? "ci.changed.github" : "ci.changed.gitlab"));
        publish.forEach((of, box) -> box.setVisible(of == provider));
        publishNote.say(MetroBundle.message(
                provider == CiProvider.GITHUB ? "ci.publish.github.note" : "ci.publish.gitlab.note"));
        refreshBaseline();
        profileNote.setVisible(choices.copyName() != null);
        if (choices.copyName() != null) {
            profileNote.say(MetroBundle.message("ci.profile.copied", choices.copyName()));
        }
        refreshIgnored();

        final boolean same = target.existing() != null && !target.replaces(choices.text());
        final boolean replaces = target.replaces(choices.text());
        fileLabel.setText(MetroBundle.message(
                same ? "ci.file.same" : replaces ? "ci.file.replace" : "ci.file.create", target.path()));
        fileLabel.setIcon(replaces ? AllIcons.General.Warning : null);
        compare.setVisible(replaces);
        otherNote.setVisible(target.other() != null);
        if (target.other() != null) {
            otherNote.say(MetroBundle.message("ci.file.other", target.other()));
        }
        setOKButtonText(MetroBundle.message(same ? "ci.ok.open" : replaces ? "ci.ok.replace" : "ci.ok.create"));
        if (!preview.getText().equals(choices.text())) {
            preview.setText(choices.text());
            preview.setCaretPosition(0);
        }
    }

    // A project that accepts something may still have much that makes the job fail
    private void refreshBaseline() {
        final int failing = failing();
        baseline.setVisible(offersBaseline());
        baselineNote.setVisible(offersBaseline());
        baseline.setText(MetroBundle.message(withoutBaseline ? "ci.baseline" : "ci.baseline.update"));
        if (withoutBaseline) {
            baselineNote.say(MetroBundle.message(
                    warnings.isSelected() ? "ci.baseline.note.warnings" : "ci.baseline.note"));
        } else if (failing > 0) {
            baselineNote.say(MetroBundle.message(
                    warnings.isSelected() ? "ci.baseline.update.note.warnings" : "ci.baseline.update.note",
                    NumberTexts.formatCount(failing), failing));
        }
    }

    private boolean offersBaseline() {
        return withoutBaseline || ProjectBaseline.isWritable(project) && failing() > 0;
    }

    // The elements of the results that the job would fail with, 0 if they do not tell as they are of another profile
    private int failing() {
        return results == null || !results.profile().equals(profile()) ? 0
                : warnings.isSelected() ? results.hotSpots() : results.errors();
    }

    // What the plugin can change goes with a check box; for the rest, where the rule is and how to go about it
    private void refreshIgnored() {
        final List<Ignored> ignored = ignoredAndNeeded();
        final List<Ignored> fixable = ignored.stream().filter(Ignored::fixable).toList();
        stopIgnoring.setVisible(!fixable.isEmpty());
        stopIgnoringNote.setVisible(!fixable.isEmpty());
        if (!fixable.isEmpty()) {
            final String names = fixable.stream().map(file -> PathUtil.getFileName(pathOf(file.fileName())))
                    .collect(Collectors.joining(", "));
            final String rule = fixable.getFirst().rule().pattern();
            // The names of several files do not fit in a check box, so they go in the note, which wraps
            stopIgnoring.setText(fixable.size() == 1 ? MetroBundle.message("ci.ignored", names)
                    : MetroBundle.message("ci.ignored.several", String.valueOf(fixable.size())));
            stopIgnoringNote.say(fixable.size() == 1 ? MetroBundle.message("ci.ignored.note", rule)
                    : MetroBundle.message("ci.ignored.note.several", rule, names));
        }
        final Ignored other = ignored.stream().filter(file -> !file.fixable()).findFirst().orElse(null);
        ignoredNote.setVisible(other != null);
        howToShare.setVisible(other != null);
        if (other != null) {
            final IgnoreRule rule = other.rule();
            ignoredNote.say(MetroBundle.message("ci.ignored.manual", pathOf(other.fileName()), rule.pattern(),
                    String.valueOf(rule.line()), String.valueOf(rule.source().getFileName())));
        }
    }

    // The files that the job reads, among those that Git ignores
    private List<Ignored> ignoredAndNeeded() {
        final List<String> needed = new ArrayList<>();
        if (offersBaseline() && baseline.isSelected() || !ProjectBaseline.acceptancesOf(project).isEmpty()) {
            needed.add(ProjectBaseline.FILE_NAME);
        }
        if (!profile().isPrebuilt()) {
            needed.add(ProjectProfiles.FILE_NAME);
        }
        if (ownOptions ? options.isSelected() : ProjectRunSettings.sharedOf(project) != null) {
            needed.add(ProjectRunSettings.FILE_NAME);
        }
        return facts.ignored().stream().filter(file -> needed.contains(file.fileName())).toList();
    }

    private @NonNls String pathOf(String fileName) {
        return SharedFiles.pathOf(project, fileName);
    }

    private CiProvider provider() {
        return providers.get(CiProvider.GITLAB).isSelected() ? CiProvider.GITLAB : CiProvider.GITHUB;
    }

    private MetricsProfile profile() {
        return profiles.getItem();
    }

    // The job sees the built-in profiles and those of the project, so one of the IDE goes with a copy in the project
    private @Nullable String copyName(MetricsProfile profile) {
        return profile.isPrebuilt() || profile.isProjectProfile() ? null
                : MetricsProfileRepository.getInstance().generateNewProfileName(profile.getName(), project);
    }

    /// What the dialog has now.
    public @NotNull Choices choices() {
        final CiProvider provider = provider();
        final MetricsProfile profile = profile();
        final String copyName = copyName(profile);
        final CiTarget target = CiTarget.of(facts, provider);
        final CiJob job = new CiJob(provider, copyName != null ? copyName : CiJob.argumentFor(profile),
                changedFiles.isSelected(), warnings.isSelected(), publish.get(provider).isSelected(),
                CiJob.versionOfTheIde(), PluginVersion.get(), facts.directory(), facts.buildTool());
        final List<Ignored> ignored = ignoredAndNeeded();
        return new Choices(provider, target, job.text(target.joins()), profile, copyName,
                offersBaseline() && baseline.isSelected(), ownOptions && options.isSelected(),
                stopIgnoring.isSelected() ? ignored.stream().filter(Ignored::fixable).map(Ignored::fileName).toList()
                        : List.of(),
                ignored.stream().map(Ignored::fileName).toList());
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        final MetricsProfile profile = profile();
        final String copyName = copyName(profile);
        final String problem = copyName == null ? null : ProjectProfiles.getInstance(project).problem();
        if (problem != null) {
            return new ValidationInfo(MetroBundle.message("ci.profile.not.copied", problem), profiles);
        }
        return profile.isPrebuilt() || CiJob.canName(copyName != null ? copyName : profile.getName()) ? null
                : new ValidationInfo(MetroBundle.message("ci.profile.unusable"), profiles);
    }

    private void showChanges() {
        final Choices choices = choices();
        final CiTarget target = choices.target();
        final FileType type = FileTypeManager.getInstance().getFileTypeByFileName("metrics.yml");
        final DiffContentFactory contents = DiffContentFactory.getInstance();
        final SimpleDiffRequest request = new SimpleDiffRequest(
                MetroBundle.message("ci.file.compare.title", target.path()),
                contents.create(project, String.valueOf(target.existing()), type),
                contents.create(project, choices.text(), type),
                MetroBundle.message("ci.file.compare.now"), MetroBundle.message("ci.file.compare.then"));
        DiffManager.getInstance().showDiff(project, request, DiffDialogHints.MODAL);
    }

    @Override
    protected @NotNull @NonNls String getHelpId() {
        return UserHelp.CONTINUOUS_INTEGRATION;
    }

    @Override
    protected @NotNull @NonNls String getDimensionServiceKey() {
        return "StauMetro.SetUpCi";
    }

    @Override
    public @NotNull JComponent getPreferredFocusedComponent() {
        return providers.get(provider());
    }

    /// A sentence under a choice, in the small and grey text of the notes of a dialog, which wraps.
    private static final class Note extends JPanel {

        private final JBLabel icon = new JBLabel();
        private @Nullable WrappingLabel label;

        Note(int indent) {
            super(new BorderLayout(JBUI.scale(4), 0));
            setBorder(JBUI.Borders.emptyLeft(indent));
            icon.setVerticalAlignment(JBLabel.TOP);
            add(icon, BorderLayout.WEST);
        }

        void setIcon(@NotNull Icon shown) {
            icon.setIcon(shown);
        }

        void say(@NotNull @Nls String sentence) {
            if (label != null) {
                if (label.getPlainText().equals(sentence)) {
                    return;
                }
                remove(label);
            }
            label = new WrappingLabel(sentence, false);
            label.setComponentStyle(UIUtil.ComponentStyle.SMALL);
            label.setForeground(UIUtil.getContextHelpForeground());
            add(label, BorderLayout.CENTER);
            revalidate();
        }

        @NotNull String text() {
            return label == null ? "" : label.getPlainText();
        }
    }

    @TestOnly
    public @NotNull JBRadioButton providerButton(@NotNull CiProvider provider) {
        return providers.get(provider);
    }

    @TestOnly
    public @NotNull ComboBox<MetricsProfile> profilesCombo() {
        return profiles;
    }

    @TestOnly
    public @NotNull JBCheckBox warningsBox() {
        return warnings;
    }

    @TestOnly
    public @NotNull JBCheckBox changedFilesBox() {
        return changedFiles;
    }

    @TestOnly
    public @NotNull JBCheckBox publishBox(@NotNull CiProvider provider) {
        return publish.get(provider);
    }

    @TestOnly
    public @NotNull JBCheckBox baselineBox() {
        return baseline;
    }

    @TestOnly
    public @NotNull String baselineText() {
        return baselineNote.text();
    }

    @TestOnly
    public @NotNull JBCheckBox optionsBox() {
        return options;
    }

    @TestOnly
    public @NotNull JBCheckBox stopIgnoringBox() {
        return stopIgnoring;
    }

    @TestOnly
    public @NotNull String stopIgnoringText() {
        return stopIgnoringNote.isVisible() ? stopIgnoringNote.text() : "";
    }

    @TestOnly
    public @NotNull ActionLink howToShareLink() {
        return howToShare;
    }

    @TestOnly
    public @NotNull String ignoredText() {
        return ignoredNote.isVisible() ? ignoredNote.text() : "";
    }

    @TestOnly
    public @NotNull String profileText() {
        return profileNote.isVisible() ? profileNote.text() : "";
    }

    @TestOnly
    public @NotNull String fileText() {
        return fileLabel.getText();
    }

    @TestOnly
    public @NotNull String otherText() {
        return otherNote.isVisible() ? otherNote.text() : "";
    }

    @TestOnly
    public @NotNull String previewText() {
        return preview.getText();
    }

    @TestOnly
    public @NotNull String okText() {
        return getOKAction().getValue(Action.NAME).toString();
    }

    @TestOnly
    public boolean offersToCompare() {
        return compare.isVisible();
    }

    @TestOnly
    public @Nullable ValidationInfo validation() {
        return doValidate();
    }
}
