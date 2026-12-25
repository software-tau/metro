package stau.metro.settings;

import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.options.ShowSettingsUtil;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.util.text.HtmlChunk;
import com.intellij.ui.HyperlinkAdapter;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import org.jetbrains.annotations.TestOnly;
import stau.metro.editor.EditorRefresh;
import stau.metro.frequency.CommitCountProvider;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.PluginLanguage;
import stau.metro.projectview.HotSpotMarks;
import stau.metro.ui.UserHelp;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import java.awt.BorderLayout;

/**
 * Settings | Tools | Stau Metro.
 */
public final class StauMetroConfigurable implements SearchableConfigurable {

    // The characters of a line of a note, as many as in a comment of the platform
    private static final int NOTE_LINE_LENGTH = 70;
    // The ids of the pages of the platform with the options of the hints and of the inspections
    @NonNls
    static final String HINTS_PAGE = "inlay.hints";
    @NonNls
    static final String INSPECTIONS_PAGE = "Errors";

    private @Nullable ComboBox<PluginLanguage> languageCombo;
    private @Nullable JBCheckBox includeGeneratedCodeBox;
    private @Nullable JBCheckBox saveHistoryBox;
    private @Nullable JBIntSpinner historyLimitSpinner;
    private @Nullable JBCheckBox projectViewHotSpotsBox;
    // Null without a version control system that counts commits: the options would do nothing
    private @Nullable JBCheckBox countCommitsBox;
    private @Nullable JBIntSpinner commitMonthsSpinner;
    private @Nullable JBCheckBox kotlinScriptsBox;
    private @Nullable JBCheckBox gradleScriptsBox;
    private @Nullable JBCheckBox otherKotlinPlatformsBox;

    @Override
    public @NotNull @NonNls String getId() {
        return "stau.metro.settings";
    }

    @Override
    public @Nls String getDisplayName() {
        return "Stau Metro";
    }

    @Override
    public @NotNull @NonNls String getHelpTopic() {
        return UserHelp.SETTINGS;
    }

    @Override
    public @NotNull JComponent createComponent() {
        languageCombo = new ComboBox<>(PluginLanguage.values());
        // Both SimpleListCellRenderer.create variants are deprecated in recent IDE versions
        languageCombo.setRenderer(new SimpleListCellRenderer<PluginLanguage>() {
            @Override
            public void customize(@NotNull JList<? extends PluginLanguage> list, PluginLanguage language, int index,
                                  boolean selected, boolean hasFocus) {
                setText(language == null ? "" : label(language));
            }
        });
        includeGeneratedCodeBox = new JBCheckBox(MetroBundle.message("settings.include.generated.code"));
        saveHistoryBox = new JBCheckBox(MetroBundle.message("settings.history.save"));
        historyLimitSpinner = new JBIntSpinner(StauMetroConfig.DEFAULT_HISTORY_LIMIT,
                StauMetroConfig.MIN_HISTORY_LIMIT, StauMetroConfig.MAX_HISTORY_LIMIT);
        final JBIntSpinner limit = historyLimitSpinner;
        saveHistoryBox.addItemListener(event -> limit.setEnabled(((JBCheckBox) event.getItem()).isSelected()));
        projectViewHotSpotsBox = new JBCheckBox(MetroBundle.message("settings.project.view.hot.spots"));
        kotlinScriptsBox = new JBCheckBox(MetroBundle.message("settings.measure.kotlin.scripts"));
        gradleScriptsBox = new JBCheckBox(MetroBundle.message("settings.measure.gradle.scripts"));
        otherKotlinPlatformsBox = new JBCheckBox(MetroBundle.message("settings.measure.other.kotlin.platforms"));
        // the Gradle scripts are scripts: without them, the option does nothing
        final JBCheckBox scripts = kotlinScriptsBox;
        final JBCheckBox gradle = gradleScriptsBox;
        scripts.addItemListener(event -> gradle.setEnabled(scripts.isSelected()));
        gradle.setEnabled(false);
        final FormBuilder form = FormBuilder.createFormBuilder()
                .addLabeledComponent(MetroBundle.message("settings.language"), languageCombo)
                .addComponentToRightColumn(note("settings.language.note"))
                .addComponent(note("settings.next.run.note"))
                // the four options that a project can share, together as on its page
                .addComponent(new TitledSeparator(MetroBundle.message("settings.measured")))
                .addComponent(includeGeneratedCodeBox)
                .addComponent(noteOf(includeGeneratedCodeBox, "settings.include.generated.code.note"))
                .addComponent(kotlinScriptsBox)
                .addComponent(under(scripts, gradle))
                .addComponent(otherKotlinPlatformsBox)
                .addComponent(noteOf(otherKotlinPlatformsBox, "settings.measure.kotlin.note"))
                .addComponent(note("settings.measure.project.note", ProjectPageName.get()))
                // high in the page, as it is looked for here and is on other pages
                .addComponent(new TitledSeparator(MetroBundle.message("settings.editor")))
                .addComponent(new SettingsPageLink(MetroBundle.message("settings.editor.hints"), HINTS_PAGE))
                .addComponent(new SettingsPageLink(MetroBundle.message("settings.editor.inspection"), INSPECTIONS_PAGE))
                .addComponent(note("settings.editor.note"))
                .addComponent(new TitledSeparator(MetroBundle.message("settings.history")))
                .addComponent(saveHistoryBox)
                .addComponent(under(saveHistoryBox, FormBuilder.createFormBuilder()
                        .addLabeledComponent(MetroBundle.message("settings.history.limit"), historyLimitSpinner)
                        .getPanel()))
                .addComponent(noteOf(saveHistoryBox, "settings.history.note"))
                .addComponent(new TitledSeparator(MetroBundle.message("settings.hot.spots")))
                .addComponent(projectViewHotSpotsBox)
                .addComponent(noteOf(projectViewHotSpotsBox, "settings.project.view.hot.spots.note"));
        if (!CommitCountProvider.EP_NAME.getExtensionList().isEmpty()) {
            addCommitOptions(form);
        }
        return form.addComponentFillVertically(new JPanel(), 0).getPanel();
    }

    private void addCommitOptions(@NotNull FormBuilder form) {
        final JBCheckBox count = new JBCheckBox(MetroBundle.message("settings.commits.count"));
        final JBIntSpinner months = new JBIntSpinner(StauMetroConfig.DEFAULT_COMMIT_MONTHS,
                StauMetroConfig.MIN_COMMIT_MONTHS, StauMetroConfig.MAX_COMMIT_MONTHS);
        count.addItemListener(event -> months.setEnabled(count.isSelected()));
        form.addComponent(count)
                .addComponent(under(count, FormBuilder.createFormBuilder()
                        .addLabeledComponent(MetroBundle.message("settings.commits.months"), months).getPanel()))
                .addComponent(noteOf(count, "settings.commits.note"));
        countCommitsBox = count;
        commitMonthsSpinner = months;
    }

    /// Opens this page when a link of a message is clicked, whatever the link says: it is the only one of the message
    public static @NotNull HyperlinkListener linkListener(@NotNull Project project) {
        return new HyperlinkAdapter() {
            @Override
            protected void hyperlinkActivated(@NotNull HyperlinkEvent event) {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, StauMetroConfigurable.class);
            }
        };
    }

    // The note of a check box, which starts where its text does: at the margin it reads as one of the whole group
    static JComponent noteOf(@NotNull JCheckBox box, @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key,
                             Object... params) {
        return under(box, note(key, params));
    }

    // What belongs to a check box, starting where its text does
    static JComponent under(@NotNull JCheckBox box, @NotNull JComponent component) {
        final JPanel panel = new JPanel(new BorderLayout());
        // the offset is in pixels already, for the scale of the IDE
        panel.setBorder(BorderFactory.createEmptyBorder(0, UIUtil.getCheckBoxTextHorizontalOffset(box), 0, 0));
        panel.add(component, BorderLayout.CENTER);
        return panel;
    }

    // A note under an option, in the small grey font of a comment and wrapped: in one line the longest ones were wider
    // than the page, which then had a horizontal scroll bar that hid their end (MTR-108). A label wraps its text only
    // as HTML of a given width, here the one of the first characters of the note
    public static JComponent note(@PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key, Object... params) {
        final String text = MetroBundle.message(key, params);
        final JBLabel label = new JBLabel(text, UIUtil.ComponentStyle.SMALL, UIUtil.FontColor.BRIGHTER);
        if (text.length() > NOTE_LINE_LENGTH) {
            final int width = label.getFontMetrics(label.getFont()).stringWidth(text.substring(0, NOTE_LINE_LENGTH));
            label.setText(HtmlChunk.div().attr("width", width).addText(text).wrapWith(HtmlChunk.html()).toString());
        }
        return label;
    }

    private static @Nls String label(PluginLanguage language) {
        return switch (language) {
            case AUTO -> MetroBundle.message("settings.language.auto");
            case EN -> MetroBundle.message("settings.language.en");
            case ES -> MetroBundle.message("settings.language.es");
        };
    }

    @Override
    public boolean isModified() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        return (languageCombo != null && languageCombo.getItem() != config.getLanguage())
                || (includeGeneratedCodeBox != null
                && includeGeneratedCodeBox.isSelected() != config.isIncludeGeneratedCode())
                || (saveHistoryBox != null && saveHistoryBox.isSelected() != config.isSaveHistory())
                || (historyLimitSpinner != null && historyLimitSpinner.getNumber() != config.getHistoryLimit())
                || (projectViewHotSpotsBox != null
                && projectViewHotSpotsBox.isSelected() != config.isMarkHotSpotsInProjectView())
                || (countCommitsBox != null && countCommitsBox.isSelected() != config.isCountCommits())
                || (commitMonthsSpinner != null && commitMonthsSpinner.getNumber() != config.getCommitMonths())
                || isKotlinModified(config);
    }

    private boolean isKotlinModified(StauMetroConfig config) {
        return kotlinScriptsBox != null && kotlinScriptsBox.isSelected() != config.isMeasureKotlinScripts()
                || gradleScriptsBox != null && gradleScriptsBox.isSelected() != config.isMeasureGradleScripts()
                || otherKotlinPlatformsBox != null
                && otherKotlinPlatformsBox.isSelected() != config.isMeasureOtherKotlinPlatforms();
    }

    @Override
    public void apply() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        if (includeGeneratedCodeBox != null) {
            config.setIncludeGeneratedCode(includeGeneratedCodeBox.isSelected());
        }
        if (saveHistoryBox != null) {
            config.setSaveHistory(saveHistoryBox.isSelected());
        }
        if (historyLimitSpinner != null) {
            config.setHistoryLimit(historyLimitSpinner.getNumber());
        }
        if (projectViewHotSpotsBox != null
                && projectViewHotSpotsBox.isSelected() != config.isMarkHotSpotsInProjectView()) {
            config.setMarkHotSpotsInProjectView(projectViewHotSpotsBox.isSelected());
            // off, the marks go from the Project view at once; on, the next run brings them
            HotSpotMarks.optionChangedInOpenProjects();
        }
        if (countCommitsBox != null) {
            config.setCountCommits(countCommitsBox.isSelected());
        }
        if (commitMonthsSpinner != null) {
            config.setCommitMonths(commitMonthsSpinner.getNumber());
        }
        final boolean kotlinChanged = isKotlinModified(config);
        boolean languageChanged = false;
        if (kotlinScriptsBox != null) {
            config.setMeasureKotlinScripts(kotlinScriptsBox.isSelected());
        }
        if (gradleScriptsBox != null) {
            config.setMeasureGradleScripts(gradleScriptsBox.isSelected());
        }
        if (otherKotlinPlatformsBox != null) {
            config.setMeasureOtherKotlinPlatforms(otherKotlinPlatformsBox.isSelected());
        }
        if (languageCombo != null) {
            // the hints and the problems in the editor are texts of the plugin
            languageChanged = languageCombo.getItem() != config.getLanguage();
            config.setLanguage(languageCombo.getItem());
        }
        if (languageChanged) {
            EditorRefresh.restartHighlighting();
        } else if (kotlinChanged) {
            // the Kotlin files that the editor measures follow the options of Kotlin, but not in a project that shares
            // its own (MTR-164)
            EditorRefresh.restartHighlighting(project -> ProjectRunSettings.sharedOf(project) == null);
        }
    }

    @Override
    public void reset() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        if (languageCombo != null) {
            languageCombo.setItem(config.getLanguage());
        }
        if (includeGeneratedCodeBox != null) {
            includeGeneratedCodeBox.setSelected(config.isIncludeGeneratedCode());
        }
        if (saveHistoryBox != null) {
            saveHistoryBox.setSelected(config.isSaveHistory());
        }
        if (historyLimitSpinner != null) {
            historyLimitSpinner.setNumber(config.getHistoryLimit());
            historyLimitSpinner.setEnabled(config.isSaveHistory());
        }
        if (projectViewHotSpotsBox != null) {
            projectViewHotSpotsBox.setSelected(config.isMarkHotSpotsInProjectView());
        }
        if (countCommitsBox != null) {
            countCommitsBox.setSelected(config.isCountCommits());
        }
        if (commitMonthsSpinner != null) {
            commitMonthsSpinner.setNumber(config.getCommitMonths());
            commitMonthsSpinner.setEnabled(config.isCountCommits());
        }
        if (kotlinScriptsBox != null) {
            kotlinScriptsBox.setSelected(config.isMeasureKotlinScripts());
        }
        if (gradleScriptsBox != null) {
            gradleScriptsBox.setSelected(config.isMeasureGradleScripts());
            gradleScriptsBox.setEnabled(config.isMeasureKotlinScripts());
        }
        if (otherKotlinPlatformsBox != null) {
            otherKotlinPlatformsBox.setSelected(config.isMeasureOtherKotlinPlatforms());
        }
    }

    @Override
    public void disposeUIResources() {
        languageCombo = null;
        includeGeneratedCodeBox = null;
        saveHistoryBox = null;
        historyLimitSpinner = null;
        projectViewHotSpotsBox = null;
        countCommitsBox = null;
        commitMonthsSpinner = null;
        kotlinScriptsBox = null;
        gradleScriptsBox = null;
        otherKotlinPlatformsBox = null;
    }

    @TestOnly
    void selectLanguage(@NotNull PluginLanguage language) {
        if (languageCombo != null) {
            languageCombo.setItem(language);
        }
    }
}
