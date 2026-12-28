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
import stau.metro.ai.AssistantTools;
import stau.metro.changes.LocalChangesProvider;
import stau.metro.editor.EditorRefresh;
import stau.metro.editor.HintSettings;
import stau.metro.frequency.CommitCountProvider;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.PluginLanguage;
import stau.metro.newcode.NewCode;
import stau.metro.projectview.HotSpotMarks;
import stau.metro.run.RunHistory;
import stau.metro.ui.UserHelp;
import stau.metro.ui.results.MetricsView;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import javax.swing.event.HyperlinkListener;
import java.awt.BorderLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Settings | Tools | Stau Metro.
 */
public final class StauMetroConfigurable implements SearchableConfigurable {

    // The characters of a line of a note: the longest ones have two lines, and no line is too long to read
    private static final int NOTE_LINE_LENGTH = 100;
    // What a line can have over that, not to leave a word alone in the next one
    private static final int NOTE_LINE_SLACK = 15;
    // Over what comes after a note, so that the note goes with the option above it
    private static final int GAP = 8;
    // The ids of the pages of the platform with the options of the hints and of the inspections
    @NonNls
    static final String HINTS_PAGE = "inlay.hints";
    @NonNls
    static final String INSPECTIONS_PAGE = "Errors";

    // The options that the page has; none while it is not open
    private final List<Option<?>> options = new ArrayList<>();
    // Those of them that decide which files are measured
    private final List<Option<?>> measuredOptions = new ArrayList<>();
    private @Nullable Option<PluginLanguage> languageOption;
    private @Nullable ComboBox<PluginLanguage> languageCombo;

    /// An option with its control on the page. The window of the settings is not modal, so the option can change
    /// elsewhere while the page is open, as in the commit window: Apply writes only what was changed on the page, which
    /// is what differs from what the page showed of the option when it was last reset.
    private static final class Option<T> {

        private final Supplier<T> control;
        private final Consumer<T> show;
        private final Supplier<T> stored;
        private final Consumer<T> store;
        private @Nullable T shown;

        Option(Supplier<T> control, Consumer<T> show, Supplier<T> stored, Consumer<T> store) {
            this.control = control;
            this.show = show;
            this.stored = stored;
            this.store = store;
        }

        // Also when only the option stored changed: that is how the platform knows that it has to reset a page left as
        // it was once its window gets the focus back
        boolean isModified() {
            return !control.get().equals(stored.get());
        }

        // Whether the option stored changed
        boolean apply() {
            if (control.get().equals(shown) || !isModified()) {
                return false;
            }
            store.accept(control.get());
            return true;
        }

        void reset() {
            shown = stored.get();
            show.accept(shown);
        }
    }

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
        disposeUIResources();
        final StauMetroConfig config = StauMetroConfig.getInstance();
        languageCombo = new ComboBox<>(PluginLanguage.values());
        // Both SimpleListCellRenderer.create variants are deprecated in recent IDE versions
        languageCombo.setRenderer(new SimpleListCellRenderer<PluginLanguage>() {
            @Override
            public void customize(@NotNull JList<? extends PluginLanguage> list, PluginLanguage language, int index,
                                  boolean selected, boolean hasFocus) {
                setText(language == null ? "" : label(language));
            }
        });
        final JBCheckBox generated = new JBCheckBox(MetroBundle.message("settings.include.generated.code"));
        final JBCheckBox onlyNewCode = new JBCheckBox(MetroBundle.message("settings.editor.new.code"));
        final JBCheckBox saveHistory = new JBCheckBox(MetroBundle.message("settings.history.save"));
        final JBIntSpinner historyLimit = new JBIntSpinner(StauMetroConfig.DEFAULT_HISTORY_LIMIT,
                StauMetroConfig.MIN_HISTORY_LIMIT, StauMetroConfig.MAX_HISTORY_LIMIT);
        enableWith(saveHistory, historyLimit);
        final JBCheckBox projectViewHotSpots = new JBCheckBox(MetroBundle.message("settings.project.view.hot.spots"));
        final JBCheckBox scripts = new JBCheckBox(MetroBundle.message("settings.measure.kotlin.scripts"));
        final JBCheckBox gradle = new JBCheckBox(MetroBundle.message("settings.measure.gradle.scripts"));
        final JBCheckBox platforms = new JBCheckBox(MetroBundle.message("settings.measure.other.kotlin.platforms"));
        // the Gradle scripts are scripts: without them, the option does nothing
        enableWith(scripts, gradle);
        languageOption = add(new Option<>(languageCombo::getItem, languageCombo::setItem, config::getLanguage,
                config::setLanguage));
        measuredOptions.addAll(List.of(
                add(generated, config::isIncludeGeneratedCode, config::setIncludeGeneratedCode),
                add(scripts, config::isMeasureKotlinScripts, config::setMeasureKotlinScripts),
                add(gradle, config::isMeasureGradleScripts, config::setMeasureGradleScripts),
                add(platforms, config::isMeasureOtherKotlinPlatforms, config::setMeasureOtherKotlinPlatforms)));
        add(onlyNewCode, NewCode::isOn, NewCode::setOn);
        add(saveHistory, config::isSaveHistory, config::setSaveHistory);
        add(historyLimit, config::getHistoryLimit, config::setHistoryLimit);
        add(projectViewHotSpots, config::isMarkHotSpotsInProjectView, on -> {
            config.setMarkHotSpotsInProjectView(on);
            // off, the marks go from the Project view at once; on, they are those of the newest results shown
            HotSpotMarks.optionChangedInOpenProjects(MetricsView::newestRunIn);
        });
        final FormBuilder form = FormBuilder.createFormBuilder()
                .addLabeledComponent(MetroBundle.message("settings.language"), languageCombo)
                .addComponentToRightColumn(note("settings.language.note"))
                // the four options that a project can share, together as on its page
                .addComponent(new TitledSeparator(MetroBundle.message("settings.measured")))
                .addComponent(note("settings.measured.note"))
                .addComponent(generated)
                .addComponent(noteOf(generated, "settings.include.generated.code.note"), 0)
                .addComponent(scripts, GAP)
                .addComponent(under(scripts, gradle))
                .addComponent(platforms)
                .addComponent(noteOf(platforms, "settings.measure.kotlin.note"), 0)
                // of the four options, not of the last one
                .addComponent(note("settings.measure.project.note", ProjectPageName.get()), GAP)
                // high in the page, as it is looked for here and is on other pages
                .addComponent(new TitledSeparator(MetroBundle.message("settings.editor")))
                .addComponent(new SettingsPageLink(MetroBundle.message("settings.editor.hints"), HINTS_PAGE,
                        HintSettings::selectIn))
                .addComponent(new SettingsPageLink(MetroBundle.message("settings.editor.inspection"), INSPECTIONS_PAGE))
                .addComponent(note("settings.editor.note"))
                .addComponent(onlyNewCode, GAP)
                .addComponent(noteOf(onlyNewCode, "settings.editor.new.code.note"), 0);
        // without a version control system that tells its changes there would be no commit to check
        if (!LocalChangesProvider.EP_NAME.getExtensionList().isEmpty()) {
            final JBCheckBox beforeCommit = new JBCheckBox(MetroBundle.message("commit.option"));
            add(beforeCommit, config::isCheckBeforeCommit, config::setCheckBeforeCommit);
            form.addComponent(beforeCommit, GAP)
                    .addComponent(noteOf(beforeCommit, "settings.editor.commit.note"), 0);
        }
        form.addComponent(new TitledSeparator(MetroBundle.message("settings.history")))
                .addComponent(saveHistory)
                .addComponent(under(saveHistory, FormBuilder.createFormBuilder()
                        .addLabeledComponent(MetroBundle.message("settings.history.limit"), historyLimit)
                        .getPanel()))
                .addComponent(noteOf(saveHistory, "settings.history.note",
                        RunHistory.MAX_DAYS, RunHistory.MAX_DAILY), 0)
                .addComponent(new TitledSeparator(MetroBundle.message("settings.hot.spots")))
                .addComponent(projectViewHotSpots)
                .addComponent(noteOf(projectViewHotSpots, "settings.project.view.hot.spots.note"), 0);
        // without a version control system that counts commits the options would do nothing
        if (!CommitCountProvider.EP_NAME.getExtensionList().isEmpty()) {
            addCommitOptions(form, config);
        }
        if (AssistantTools.areLoaded()) {
            form.addComponent(new TitledSeparator(MetroBundle.message("settings.assistants")))
                    .addComponent(new SettingsPageLink(MetroBundle.message("settings.assistants.server"),
                            AssistantTools.SETTINGS_PAGE))
                    .addComponent(note("settings.assistants.note"), 0);
        }
        return form.addComponentFillVertically(new JPanel(), 0).getPanel();
    }

    private void addCommitOptions(@NotNull FormBuilder form, @NotNull StauMetroConfig config) {
        final JBCheckBox count = new JBCheckBox(MetroBundle.message("settings.commits.count"));
        final JBIntSpinner months = new JBIntSpinner(StauMetroConfig.DEFAULT_COMMIT_MONTHS,
                StauMetroConfig.MIN_COMMIT_MONTHS, StauMetroConfig.MAX_COMMIT_MONTHS);
        enableWith(count, months);
        form.addComponent(count, GAP)
                .addComponent(under(count, FormBuilder.createFormBuilder()
                        .addLabeledComponent(MetroBundle.message("settings.commits.months"), months).getPanel()))
                .addComponent(noteOf(count, "settings.commits.note"), 0);
        add(count, config::isCountCommits, config::setCountCommits);
        add(months, config::getCommitMonths, config::setCommitMonths);
    }

    private <T> Option<T> add(Option<T> option) {
        options.add(option);
        return option;
    }

    private Option<Boolean> add(JCheckBox box, Supplier<Boolean> stored, Consumer<Boolean> store) {
        return add(new Option<>(box::isSelected, box::setSelected, stored, store));
    }

    private Option<Integer> add(JBIntSpinner spinner, Supplier<Integer> stored, Consumer<Integer> store) {
        return add(new Option<>(spinner::getNumber, spinner::setNumber, stored, store));
    }

    // The control of an option that does nothing without another, whose box is not checked yet
    private static void enableWith(JCheckBox box, JComponent control) {
        control.setEnabled(false);
        box.addItemListener(event -> control.setEnabled(box.isSelected()));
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
        final JBLabel label = new JBLabel("", UIUtil.ComponentStyle.SMALL);
        // BRIGHTER is almost the color of the options in a light theme, and the page read as a document
        label.setForeground(UIUtil.getContextHelpForeground());
        setWrapped(label, MetroBundle.message(key, params));
        return label;
    }

    // Shows a text in as many lines as a note has
    static void setWrapped(@NotNull JBLabel label, @NotNull @Nls String text) {
        if (text.length() > NOTE_LINE_LENGTH + NOTE_LINE_SLACK) {
            final int width = label.getFontMetrics(label.getFont()).stringWidth(text.substring(0, NOTE_LINE_LENGTH));
            label.setText(HtmlChunk.div().attr("width", width).addText(text).wrapWith(HtmlChunk.html()).toString());
        } else {
            label.setText(text);
        }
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
        return options.stream().anyMatch(Option::isModified);
    }

    /// Writes the options changed on the page, and then shows those that changed elsewhere meanwhile.
    @Override
    public void apply() {
        final List<Option<?>> changed = options.stream().filter(Option::apply).toList();
        reset();
        if (changed.contains(languageOption)) {
            // the hints and the problems in the editor are texts of the plugin
            EditorRefresh.restartHighlighting();
        } else if (changed.stream().anyMatch(measuredOptions::contains)) {
            // the Kotlin files that the editor measures follow the options of Kotlin, and what the tab of the current
            // file says of a generated one follows that of the generated code, but not in a project that shares its own
            // (MTR-164)
            EditorRefresh.restartHighlighting(project -> ProjectRunSettings.sharedOf(project) == null);
        }
    }

    @Override
    public void reset() {
        options.forEach(Option::reset);
    }

    @Override
    public void disposeUIResources() {
        options.clear();
        measuredOptions.clear();
        languageOption = null;
        languageCombo = null;
    }

    @TestOnly
    void selectLanguage(@NotNull PluginLanguage language) {
        if (languageCombo != null) {
            languageCombo.setItem(language);
        }
    }
}
