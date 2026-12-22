package stau.metro.settings;

import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.project.Project;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.JBUI;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.event.HierarchyEvent;
import java.util.Objects;

/// Settings | Tools | Stau Metro | Project: the measurement options that the project shares in
/// `.idea/stau-metro-run.xml` ([ProjectRunSettings]), which go before those of the IDE on the parent page
/// ([StauMetroConfigurable]) for this project and in the CI command. A page of its own, so that the options of the IDE
/// never change meaning; not shown for the default project, which cannot share.
///
/// Unchecked, the four options show those of the IDE, which apply, and cannot be edited; checking the box starts the
/// project with them. A file that this version did not read exactly ([ProjectRunSettings#isReadOnly]) is shown and
/// left to be edited by hand.
public final class ProjectRunSettingsConfigurable implements SearchableConfigurable {

    private final Project project;
    private @Nullable JBCheckBox shareBox;
    private @Nullable JBCheckBox includeGeneratedCodeBox;
    private @Nullable JBCheckBox kotlinScriptsBox;
    private @Nullable JBCheckBox gradleScriptsBox;
    private @Nullable JBCheckBox otherKotlinPlatformsBox;
    private @Nullable JComponent readOnlyNote;
    // What the page showed when it was last reset or applied: shown again, a page left as it was follows the file,
    // which may have changed on disk meanwhile
    private @Nullable RunSettings shownShared;

    public ProjectRunSettingsConfigurable(@NotNull Project project) {
        this.project = project;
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
    public @NotNull JComponent createComponent() {
        shareBox = new JBCheckBox(MetroBundle.message("settings.share.run.settings"));
        includeGeneratedCodeBox = new JBCheckBox(MetroBundle.message("settings.include.generated.code"));
        kotlinScriptsBox = new JBCheckBox(MetroBundle.message("settings.measure.kotlin.scripts"));
        gradleScriptsBox = new JBCheckBox(MetroBundle.message("settings.measure.gradle.scripts"));
        otherKotlinPlatformsBox = new JBCheckBox(MetroBundle.message("settings.measure.other.kotlin.platforms"));
        readOnlyNote = StauMetroConfigurable.note("settings.share.run.settings.read.only");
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
        final int indent = UIUtil.getCheckBoxTextHorizontalOffset(share);
        final JPanel options = FormBuilder.createFormBuilder()
                .addComponent(includeGeneratedCodeBox)
                .addComponent(kotlinScriptsBox)
                .addComponent(indented(gradleScriptsBox, indent))
                .addComponent(otherKotlinPlatformsBox)
                .getPanel();
        final JPanel page = FormBuilder.createFormBuilder()
                .addComponent(share)
                .addComponent(indented(options, indent))
                .addComponent(StauMetroConfigurable.note("settings.share.run.settings.note"))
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
        if (shareBox != null && Objects.equals(onPage(), shownShared)) {
            reset();
        }
    }

    private static JComponent indented(@NotNull JComponent component, int indent) {
        final JPanel panel = new JPanel(new BorderLayout());
        panel.setBorder(JBUI.Borders.emptyLeft(indent));
        panel.add(component, BorderLayout.CENTER);
        return panel;
    }

    // The options can be edited while the project shares them, the Gradle scripts with the scripts, and nothing in a
    // file kept as it is
    private void updateEnabled() {
        final boolean editable = !ProjectRunSettings.getInstance(project).isReadOnly();
        final boolean shared = editable && shareBox != null && shareBox.isSelected();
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
        if (readOnlyNote != null) {
            readOnlyNote.setVisible(!editable);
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

    @Override
    public boolean isModified() {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(project);
        return shareBox != null && !store.isReadOnly() && !Objects.equals(onPage(), store.getShared());
    }

    /// Writes or deletes the file; the editor of the project follows ([RunSettingsListener]).
    @Override
    public void apply() {
        final ProjectRunSettings store = ProjectRunSettings.getInstance(project);
        if (shareBox != null && !store.isReadOnly()) {
            store.setShared(onPage());
            // the platform does not reset the page after Apply, which leaves the dialog open
            shownShared = onPage();
        }
    }

    @Override
    public void reset() {
        final RunSettings shared = ProjectRunSettings.getInstance(project).getShared();
        shownShared = shared;
        if (shareBox != null) {
            shareBox.setSelected(shared != null);
        }
        show(shared != null ? shared : RunSettings.ide());
        updateEnabled();
    }

    @Override
    public void disposeUIResources() {
        shareBox = null;
        includeGeneratedCodeBox = null;
        kotlinScriptsBox = null;
        gradleScriptsBox = null;
        otherKotlinPlatformsBox = null;
        readOnlyNote = null;
    }
}
