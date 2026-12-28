package stau.metro.settings;

import com.intellij.icons.AllIcons;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.sharing.SharedFilesCheck;
import stau.metro.ui.UserHelp;

import javax.swing.*;
import java.awt.event.HierarchyEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/// Settings | Tools | Stau Metro | Project: what `.idea/stau-metro-run.xml` has ([ProjectRunSettings]), the code that
/// the project excludes from the metrics and the measurement options that it shares, which go before those of the IDE on
/// the parent page ([StauMetroConfigurable]) for this project and in the CI command. A page of its own, so that the
/// options of the IDE never change meaning; not shown for the default project, which cannot share.
///
/// The list of excluded code is of the project in any case, whether it shares the options or not, and so comes first,
/// apart from the box.
///
/// Unchecked, the four options show those of the IDE, which apply, and cannot be edited; checking the box starts the
/// project with them. A file that this version did not read exactly ([ProjectRunSettings#isReadOnly]) is shown and
/// left to be edited by hand, and one that cannot be read, as with a merge conflict, says so.
public final class ProjectRunSettingsConfigurable implements SearchableConfigurable {

    private final Project project;
    private @Nullable ExcludedCodePanel excludedPanel;
    // Ends with the page
    private @Nullable Disposable lifetime;
    private @Nullable JBCheckBox shareBox;
    private @Nullable JBCheckBox includeGeneratedCodeBox;
    private @Nullable JBCheckBox kotlinScriptsBox;
    private @Nullable JBCheckBox gradleScriptsBox;
    private @Nullable JBCheckBox otherKotlinPlatformsBox;
    private @Nullable JComponent readOnlyNote;
    // Over the list, as nothing on the page is of the file
    private @Nullable JBLabel damagedNote;
    // What the page showed when it was last reset or applied: shown again, a page left as it was follows the file,
    // which may have changed on disk or outside the page meanwhile, and Apply writes only what differs from this
    private @Nullable RunSettings shownShared;
    private @NotNull ExcludedCode shownExcluded = ExcludedCode.NONE;

    public ProjectRunSettingsConfigurable(@NotNull Project project) {
        this.project = project;
    }

    /// Opens the settings at this page.
    public static void show(@NotNull Project project) {
        ShowSettingsUtil.getInstance().showSettingsDialog(project, ProjectRunSettingsConfigurable.class);
    }

    @Override
    public @NotNull @NonNls String getId() {
        return "stau.metro.settings.project";
    }

    @Override
    public @Nls String getDisplayName() {
        return MetroBundle.message("settings.project.page");
    }

    @Override
    public @NotNull @NonNls String getHelpTopic() {
        return UserHelp.SETTINGS;
    }

    @Override
    public @NotNull JComponent createComponent() {
        disposeUIResources();
        final String file = SharedFiles.pathOf(project, ProjectRunSettings.FILE_NAME);
        final Disposable pageLifetime = Disposer.newDisposable("Stau Metro project page");
        lifetime = pageLifetime;
        excludedPanel = new ExcludedCodePanel(project, pageLifetime);
        shareBox = new JBCheckBox(MetroBundle.message("settings.share.run.settings"));
        includeGeneratedCodeBox = new JBCheckBox(MetroBundle.message("settings.include.generated.code"));
        kotlinScriptsBox = new JBCheckBox(MetroBundle.message("settings.measure.kotlin.scripts"));
        gradleScriptsBox = new JBCheckBox(MetroBundle.message("settings.measure.gradle.scripts"));
        otherKotlinPlatformsBox = new JBCheckBox(MetroBundle.message("settings.measure.other.kotlin.platforms"));
        readOnlyNote = StauMetroConfigurable.note("settings.share.run.settings.read.only");
        damagedNote = new JBLabel(AllIcons.General.Warning);
        damagedNote.setVerticalTextPosition(SwingConstants.TOP);
        final JBCheckBox share = shareBox;
        share.addItemListener(event -> {
            if (!share.isSelected()) {
                // the options of the IDE apply again
                show(RunSettings.ide());
            }
            updateEnabled();
        });
        kotlinScriptsBox.addItemListener(event -> updateEnabled());
        // the options are indented under the box that shares them, and the Gradle scripts under the scripts
        final JPanel options = FormBuilder.createFormBuilder()
                .addComponent(includeGeneratedCodeBox)
                .addComponent(kotlinScriptsBox)
                .addComponent(StauMetroConfigurable.under(kotlinScriptsBox, gradleScriptsBox))
                .addComponent(otherKotlinPlatformsBox)
                .getPanel();
        final JPanel page = FormBuilder.createFormBuilder()
                .addComponent(damagedNote)
                .addComponent(new TitledSeparator(MetroBundle.message("settings.excluded")))
                .addComponent(StauMetroConfigurable.note("settings.excluded.note"))
                .addComponent(excludedPanel.getComponent())
                .addComponent(StauMetroConfigurable.note("settings.excluded.file.note", file))
                .addComponent(new TitledSeparator(MetroBundle.message("settings.measured")))
                .addComponent(share)
                .addComponent(StauMetroConfigurable.under(share, options))
                .addComponent(StauMetroConfigurable.noteOf(share, "settings.share.run.settings.note", file))
                .addComponent(readOnlyNote)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
        page.addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && page.isShowing()) {
                resetIfUnchanged();
            }
        });
        return page;
    }

    // Shows the options as they are now unless the user changed them on the page
    void resetIfUnchanged() {
        if (shareBox != null && Objects.equals(onPage(), shownShared) && excludedOnPage().equals(shownExcluded)) {
            reset();
        }
    }

    // The options can be edited while the project shares them, the Gradle scripts with the scripts, and nothing in a
    // file kept as it is
    private void updateEnabled() {
        final boolean editable = !ProjectRunSettings.getInstance(project).isReadOnly();
        final boolean shared = editable && shareBox != null && shareBox.isSelected();
        if (excludedPanel != null) {
            excludedPanel.setEnabled(editable);
        }
        if (shareBox != null) {
            shareBox.setEnabled(editable);
        }
        for (JBCheckBox box : new JBCheckBox[]{includeGeneratedCodeBox, kotlinScriptsBox, otherKotlinPlatformsBox}) {
            if (box != null) {
                box.setEnabled(shared);
            }
        }
        if (gradleScriptsBox != null && kotlinScriptsBox != null) {
            gradleScriptsBox.setEnabled(shared && kotlinScriptsBox.isSelected());
        }
        final SharedFile file = ProjectRunSettings.getInstance(project).getFile();
        final String problem = file.problem();
        if (readOnlyNote != null) {
            readOnlyNote.setVisible(!editable && problem == null);
        }
        if (damagedNote != null) {
            damagedNote.setVisible(problem != null);
            StauMetroConfigurable.setWrapped(damagedNote, problem == null ? "" : problem + " " + file.consequence());
        }
    }

    private void show(@NotNull RunSettings settings) {
        if (includeGeneratedCodeBox == null || kotlinScriptsBox == null || gradleScriptsBox == null
                || otherKotlinPlatformsBox == null) {
            return;
        }
        includeGeneratedCodeBox.setSelected(settings.includeGeneratedCode());
        kotlinScriptsBox.setSelected(settings.measureKotlinScripts());
        gradleScriptsBox.setSelected(settings.measureGradleScripts());
        otherKotlinPlatformsBox.setSelected(settings.measureOtherKotlinPlatforms());
    }

    // What the page would share: the options on screen while the box is checked, else none
    private @Nullable RunSettings onPage() {
        if (shareBox == null || !shareBox.isSelected() || includeGeneratedCodeBox == null || kotlinScriptsBox == null
                || gradleScriptsBox == null || otherKotlinPlatformsBox == null) {
            return null;
        }
        return new RunSettings(includeGeneratedCodeBox.isSelected(), kotlinScriptsBox.isSelected(),
                gradleScriptsBox.isSelected(), otherKotlinPlatformsBox.isSelected());
    }

    private @NotNull ExcludedCode excludedOnPage() {
        return excludedPanel == null ? ExcludedCode.NONE : excludedPanel.list();
    }

    // For tests
    @Nullable ExcludedCodePanel getExcludedPanel() {
        return excludedPanel;
    }

    @Override
    public boolean isModified() {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(project);
        return shareBox != null && !store.isReadOnly() && (!Objects.equals(onPage(), store.getShared())
                || !excludedOnPage().equals(store.getExcluded()));
    }

    /// Writes or deletes the file; the editor of the project follows ([RunSettingsListener]). Only what was changed on
    /// the page is written: the window of the settings is not modal, so the file may have changed meanwhile, as with
    /// **Exclude from Metrics** in the Project view.
    @Override
    public void apply() {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(project);
        if (shareBox != null && !store.isReadOnly()) {
            store.change(sharedToWrite(store.getShared()), excludedToWrite(store.getExcluded()));
            // the platform does not reset the page after Apply, which leaves the dialog open
            reset();
            if (shownShared != null || !shownExcluded.isEmpty()) {
                SharedFilesCheck.getInstance(project).written(ProjectRunSettings.FILE_NAME);
            }
        }
    }

    // The options that the project shares now, with those that were changed on the page
    private @Nullable RunSettings sharedToWrite(@Nullable RunSettings now) {
        final RunSettings page = onPage();
        if (Objects.equals(page, shownShared)) {
            return now;
        }
        if (page == null || now == null) {
            return page;
        }
        final RunSettings shown = shownShared != null ? shownShared : RunSettings.ide();
        return new RunSettings(
                optionToWrite(shown.includeGeneratedCode(), page.includeGeneratedCode(), now.includeGeneratedCode()),
                optionToWrite(shown.measureKotlinScripts(), page.measureKotlinScripts(), now.measureKotlinScripts()),
                optionToWrite(shown.measureGradleScripts(), page.measureGradleScripts(), now.measureGradleScripts()),
                optionToWrite(shown.measureOtherKotlinPlatforms(), page.measureOtherKotlinPlatforms(),
                        now.measureOtherKotlinPlatforms()));
    }

    private static boolean optionToWrite(boolean shown, boolean page, boolean now) {
        return page != shown ? page : now;
    }

    // The list that the project has now, with what was added on the page and without what was removed there
    private @NotNull ExcludedCode excludedToWrite(@NotNull ExcludedCode now) {
        final List<String> page = excludedOnPage().patterns();
        final List<String> shown = shownExcluded.patterns();
        final Set<String> patterns = new HashSet<>(now.patterns());
        shown.stream().filter(pattern -> !page.contains(pattern)).forEach(patterns::remove);
        page.stream().filter(pattern -> !shown.contains(pattern)).forEach(patterns::add);
        return ExcludedCode.of(patterns);
    }

    @Override
    public void reset() {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(project);
        final RunSettings shared = store.getShared();
        shownShared = shared;
        shownExcluded = store.getExcluded();
        // after Apply it usually shows it already, with a row selected
        if (excludedPanel != null && !excludedPanel.list().equals(shownExcluded)) {
            excludedPanel.show(shownExcluded);
        }
        if (shareBox != null) {
            shareBox.setSelected(shared != null);
        }
        show(shared != null ? shared : RunSettings.ide());
        updateEnabled();
    }

    @Override
    public void disposeUIResources() {
        if (lifetime != null) {
            Disposer.dispose(lifetime);
            lifetime = null;
        }
        excludedPanel = null;
        shareBox = null;
        includeGeneratedCodeBox = null;
        kotlinScriptsBox = null;
        gradleScriptsBox = null;
        otherKotlinPlatformsBox = null;
        readOnlyNote = null;
        damagedNote = null;
    }
}
