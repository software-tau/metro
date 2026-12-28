package stau.metro.settings;

import com.intellij.ide.impl.HeadlessDataManager;
import com.intellij.openapi.actionSystem.DataSink;
import com.intellij.openapi.actionSystem.UiDataProvider;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableEP;
import com.intellij.openapi.options.ConfigurableGroup;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.options.ex.Settings;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.TitledSeparator;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.EmptyIcon;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.concurrency.Promise;
import org.jetbrains.concurrency.Promises;
import stau.metro.ai.AssistantTools;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.editor.FileMetricsListener;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.PluginLanguage;
import stau.metro.newcode.NewCode;
import stau.metro.testutil.FakeCommitCountProvider;
import stau.metro.ui.UserHelp;

import javax.swing.*;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public class StauMetroConfigurableTest extends BasePlatformTestCase {

    private StauMetroConfig config;
    private PluginLanguage saved;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        config = StauMetroConfig.getInstance();
        saved = config.getLanguage();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            config.setLanguage(saved);
        } finally {
            super.tearDown();
        }
    }

    @SuppressWarnings("unchecked")
    public void testLanguagesAreShownByName() {
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            final ComboBox<PluginLanguage> combo =
                    UIUtil.findComponentOfType(configurable.createComponent(), ComboBox.class);
            assertNotNull(combo);
            final JList<PluginLanguage> list = new JList<>(PluginLanguage.values());
            final Map<PluginLanguage, String> expected = Map.of(PluginLanguage.AUTO, "Automatic (IDE language)",
                    PluginLanguage.EN, "English", PluginLanguage.ES, "Español");
            for (PluginLanguage language : PluginLanguage.values()) {
                final JLabel label = (JLabel) combo.getRenderer()
                        .getListCellRendererComponent(list, language, language.ordinal(), false, false);
                assertEquals(expected.get(language), label.getText());
            }
        } finally {
            configurable.disposeUIResources();
        }
    }

    public void testTheGeneratedCodeOptionIsApplied() {
        final boolean savedGenerated = config.isIncludeGeneratedCode();
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            config.setIncludeGeneratedCode(false);
            final JCheckBox box = UIUtil.findComponentOfType(configurable.createComponent(), JCheckBox.class);
            assertNotNull(box);
            assertEquals("Measure generated code", box.getText());
            configurable.reset();
            assertFalse(box.isSelected());
            assertFalse(configurable.isModified());

            box.setSelected(true);
            assertTrue(configurable.isModified());
            configurable.apply();

            assertTrue(config.isIncludeGeneratedCode());
            assertFalse(configurable.isModified());
        } finally {
            configurable.disposeUIResources();
            config.setIncludeGeneratedCode(savedGenerated);
        }
    }

    // An option of the page with its control, and how it changes outside the page
    private record Elsewhere(Supplier<Object> control, Supplier<Object> stored, Runnable change) {

        static Elsewhere of(JCheckBox box, Supplier<Boolean> stored, Consumer<Boolean> store) {
            return new Elsewhere(box::isSelected, stored::get, () -> store.accept(!stored.get()));
        }

        static Elsewhere of(JBIntSpinner spinner, Supplier<Integer> stored, Consumer<Integer> store) {
            return new Elsewhere(spinner::getNumber, stored::get, () -> store.accept(stored.get() + 1));
        }
    }

    /// The window of the settings is not modal: with a change of the page not applied yet, the commit window, the tab of
    /// the changes or another window of the settings may change any other option, which Apply does not undo
    public void testApplyKeepsWhatChangedElsewhere() {
        new FakeCommitCountProvider(Map.of()).install(getTestRootDisposable());
        final StauMetroConfig before = config.getState();
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            final JComponent panel = configurable.createComponent();
            final List<JCheckBox> boxes = UIUtil.findComponentsOfType(panel, JCheckBox.class);
            final List<JBIntSpinner> spinners = UIUtil.findComponentsOfType(panel, JBIntSpinner.class);
            final ComboBox<?> language = UIUtil.findComponentOfType(panel, ComboBox.class);
            final JCheckBox generated = box(boxes, "Measure generated code");
            final JCheckBox marks = box(boxes, "Mark hot spots in the Project view");
            final List<Elsewhere> others = List.of(
                    new Elsewhere(language::getItem, config::getLanguage, () -> config.setLanguage(PluginLanguage.ES)),
                    Elsewhere.of(box(boxes, "Measure Kotlin scripts (.kts)"), config::isMeasureKotlinScripts,
                            config::setMeasureKotlinScripts),
                    Elsewhere.of(box(boxes, "Include Gradle scripts (.gradle.kts)"), config::isMeasureGradleScripts,
                            config::setMeasureGradleScripts),
                    Elsewhere.of(box(boxes, "Measure Kotlin of other platforms (common, JS, Wasm, native)"),
                            config::isMeasureOtherKotlinPlatforms, config::setMeasureOtherKotlinPlatforms),
                    Elsewhere.of(box(boxes, "Only new code: show only the classes and methods that you have changed"),
                            NewCode::isOn, NewCode::setOn),
                    Elsewhere.of(box(boxes, "Check metrics before each commit"), config::isCheckBeforeCommit,
                            config::setCheckBeforeCommit),
                    Elsewhere.of(box(boxes, "Save every run in the history of the project"), config::isSaveHistory,
                            config::setSaveHistory),
                    Elsewhere.of(spinners.get(0), config::getHistoryLimit, config::setHistoryLimit),
                    Elsewhere.of(marks, config::isMarkHotSpotsInProjectView, config::setMarkHotSpotsInProjectView),
                    Elsewhere.of(box(boxes, "Count the commits that changed the files of the hot spots"),
                            config::isCountCommits, config::setCountCommits),
                    Elsewhere.of(spinners.get(1), config::getCommitMonths, config::setCommitMonths));
            assertEquals("every other control of the page", boxes.size() + spinners.size(), others.size());

            // the page is behind for every option but one
            configurable.reset();
            final boolean measured = config.isIncludeGeneratedCode();
            generated.setSelected(!measured);
            others.forEach(option -> option.change().run());
            final List<Object> expected = others.stream().map(option -> option.stored().get()).toList();
            configurable.apply();

            assertEquals(!measured, config.isIncludeGeneratedCode());
            assertEquals(expected, others.stream().map(option -> option.stored().get()).toList());
            assertEquals("the page shows them", expected, others.stream().map(option -> option.control().get()).toList());
            assertFalse(configurable.isModified());

            // and for that one, with a change of another
            marks.setSelected(!marks.isSelected());
            config.setIncludeGeneratedCode(measured);
            configurable.apply();
            assertEquals(marks.isSelected(), config.isMarkHotSpotsInProjectView());
            assertEquals(measured, config.isIncludeGeneratedCode());
            assertEquals(measured, generated.isSelected());
            assertFalse(configurable.isModified());
        } finally {
            configurable.disposeUIResources();
            config.loadState(before);
        }
    }

    /// Changed on the page and elsewhere, the page wins: what it has is what the user sees when it is applied
    public void testApplyWritesWhatThePageHasOfAnOptionThatChangedInBoth() {
        final int savedLimit = config.getHistoryLimit();
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            config.setHistoryLimit(20);
            final JBIntSpinner spinner =
                    UIUtil.findComponentOfType(configurable.createComponent(), JBIntSpinner.class);
            configurable.reset();
            spinner.setNumber(7);
            config.setHistoryLimit(50);
            configurable.apply();
            assertEquals(7, config.getHistoryLimit());

            // left as it was, the page says that it is behind: the platform resets it when its window gets the focus
            config.setHistoryLimit(30);
            assertTrue(configurable.isModified());
            configurable.reset();
            assertEquals(30, spinner.getNumber());
            assertFalse(configurable.isModified());
        } finally {
            configurable.disposeUIResources();
            config.setHistoryLimit(savedLimit);
        }
    }

    // The same option as in the commit window and in the tab of the changes
    public void testTheCheckOfTheCommitsIsApplied() {
        final boolean savedCheck = config.isCheckBeforeCommit();
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            config.setCheckBeforeCommit(false);
            final JCheckBox box = UIUtil.uiTraverser(configurable.createComponent()).filter(JCheckBox.class)
                    .filter(each -> "Check metrics before each commit".equals(each.getText())).single();
            assertNotNull(box);
            configurable.reset();
            assertFalse(box.isSelected());
            assertFalse(configurable.isModified());

            box.setSelected(true);
            assertTrue(configurable.isModified());
            configurable.apply();

            assertTrue(config.isCheckBeforeCommit());
            assertFalse(configurable.isModified());
        } finally {
            configurable.disposeUIResources();
            config.setCheckBeforeCommit(savedCheck);
        }
    }

    // MTR-82: the options of the history of the runs
    public void testTheHistoryOptionsAreApplied() {
        final boolean savedHistory = config.isSaveHistory();
        final int savedLimit = config.getHistoryLimit();
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            config.setSaveHistory(true);
            config.setHistoryLimit(20);
            final JComponent panel = configurable.createComponent();
            final JCheckBox box = UIUtil.findComponentsOfType(panel, JCheckBox.class).stream()
                    .filter(candidate -> "Save every run in the history of the project".equals(candidate.getText()))
                    .findFirst().orElseThrow();
            final JBIntSpinner spinner = UIUtil.findComponentOfType(panel, JBIntSpinner.class);
            assertNotNull(spinner);
            configurable.reset();
            assertTrue(box.isSelected());
            assertEquals(20, spinner.getNumber());
            assertTrue(spinner.isEnabled());
            assertFalse(configurable.isModified());

            spinner.setNumber(7);
            assertTrue(configurable.isModified());
            box.setSelected(false);
            assertFalse(spinner.isEnabled());
            configurable.apply();

            assertFalse(config.isSaveHistory());
            assertEquals(7, config.getHistoryLimit());
            assertFalse(configurable.isModified());
        } finally {
            configurable.disposeUIResources();
            config.setSaveHistory(savedHistory);
            config.setHistoryLimit(savedLimit);
        }
    }

    // MTR-167: the marks of the Project view, off by default
    public void testTheProjectViewOptionIsApplied() {
        final boolean savedMarks = config.isMarkHotSpotsInProjectView();
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            config.setMarkHotSpotsInProjectView(false);
            final JCheckBox box = box(UIUtil.findComponentsOfType(configurable.createComponent(), JCheckBox.class),
                    "Mark hot spots in the Project view");
            configurable.reset();
            assertFalse(box.isSelected());
            assertFalse(configurable.isModified());

            box.setSelected(true);
            assertTrue(configurable.isModified());
            configurable.apply();
            assertTrue(config.isMarkHotSpotsInProjectView());
            assertFalse(configurable.isModified());

            box.setSelected(false);
            configurable.apply();
            assertFalse(config.isMarkHotSpotsInProjectView());
        } finally {
            configurable.disposeUIResources();
            config.setMarkHotSpotsInProjectView(savedMarks);
        }
    }

    // MTR-194: the commits that changed the files of the hot spots
    public void testTheCommitOptionsAreApplied() {
        new FakeCommitCountProvider(Map.of()).install(getTestRootDisposable());
        final boolean savedCount = config.isCountCommits();
        final int savedMonths = config.getCommitMonths();
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            config.setCountCommits(true);
            config.setCommitMonths(12);
            final JComponent panel = configurable.createComponent();
            final JCheckBox box = box(UIUtil.findComponentsOfType(panel, JCheckBox.class),
                    "Count the commits that changed the files of the hot spots");
            final JBIntSpinner months = UIUtil.findComponentsOfType(panel, JBIntSpinner.class).get(1);
            configurable.reset();
            assertTrue(box.isSelected());
            assertEquals(12, months.getNumber());
            assertFalse(configurable.isModified());

            months.setNumber(6);
            assertTrue(configurable.isModified());
            box.setSelected(false);
            assertFalse(months.isEnabled());
            configurable.apply();

            assertFalse(config.isCountCommits());
            assertEquals(6, config.getCommitMonths());
            assertFalse(configurable.isModified());
        } finally {
            configurable.disposeUIResources();
            config.setCountCommits(savedCount);
            config.setCommitMonths(savedMonths);
        }
    }

    // Without the Git plugin the options would do nothing
    public void testTheCommitOptionsAreNotShownWithoutAProvider() {
        FakeCommitCountProvider.installNone(getTestRootDisposable());
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            final JComponent panel = configurable.createComponent();
            configurable.reset();
            assertEquals(1, UIUtil.findComponentsOfType(panel, JBIntSpinner.class).size());
            assertFalse(configurable.isModified());
            configurable.apply();
        } finally {
            configurable.disposeUIResources();
        }
    }

    private static JCheckBox box(List<JCheckBox> boxes, String text) {
        for (JCheckBox box : boxes) {
            if (text.equals(box.getText())) {
                return box;
            }
        }
        throw new AssertionError("No check box " + text + " in " + boxes.stream().map(JCheckBox::getText).toList());
    }

    // The three Kotlin options, off by default; the Gradle scripts can be chosen only with the scripts
    public void testTheKotlinOptionsAreApplied() {
        final boolean savedScripts = config.isMeasureKotlinScripts();
        final boolean savedGradle = config.isMeasureGradleScripts();
        final boolean savedPlatforms = config.isMeasureOtherKotlinPlatforms();
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            config.setMeasureKotlinScripts(false);
            config.setMeasureGradleScripts(false);
            config.setMeasureOtherKotlinPlatforms(false);
            final List<JCheckBox> boxes = UIUtil.findComponentsOfType(configurable.createComponent(), JCheckBox.class);
            final JCheckBox scripts = box(boxes, "Measure Kotlin scripts (.kts)");
            final JCheckBox gradle = box(boxes, "Include Gradle scripts (.gradle.kts)");
            final JCheckBox platforms = box(boxes, "Measure Kotlin of other platforms (common, JS, Wasm, native)");
            configurable.reset();
            assertFalse(scripts.isSelected());
            assertFalse(gradle.isSelected());
            assertFalse(gradle.isEnabled());
            assertFalse(platforms.isSelected());
            assertFalse(configurable.isModified());

            scripts.setSelected(true);
            assertTrue(gradle.isEnabled());
            assertTrue(configurable.isModified());
            gradle.setSelected(true);
            platforms.setSelected(true);
            configurable.apply();
            assertTrue(config.isMeasureKotlinScripts());
            assertTrue(config.isMeasureGradleScripts());
            assertTrue(config.isMeasureOtherKotlinPlatforms());
            assertFalse(configurable.isModified());

            scripts.setSelected(false);
            assertFalse(gradle.isEnabled());
            configurable.apply();
            assertFalse(config.isMeasureKotlinScripts());
            assertTrue(config.isMeasureOtherKotlinPlatforms());

            configurable.reset();
            assertFalse(scripts.isSelected());
            assertTrue(gradle.isSelected());
            assertFalse(gradle.isEnabled());
        } finally {
            configurable.disposeUIResources();
            config.setMeasureKotlinScripts(savedScripts);
            config.setMeasureGradleScripts(savedGradle);
            config.setMeasureOtherKotlinPlatforms(savedPlatforms);
        }
    }

    /// MTR-108: in one line the longest notes made the page wider than the dialog, which hid their end
    public void testTheNotesUnderTheOptionsAreWrapped() {
        for (final PluginLanguage language : List.of(PluginLanguage.EN, PluginLanguage.ES)) {
            config.setLanguage(language);
            final StauMetroConfigurable configurable = new StauMetroConfigurable();
            try {
                final JComponent panel = configurable.createComponent();
                final int longestNoteInOneLine = Stream.of("settings.language.note",
                                "settings.include.generated.code.note", "settings.history.note",
                                "settings.project.view.hot.spots.note", "settings.commits.note", "settings.editor.note",
                                "settings.measure.kotlin.note",
                                "settings.measure.project.note")
                        .mapToInt(key -> new JBLabel(MetroBundle.message(key, ProjectPageName.get()), UIUtil.ComponentStyle.SMALL,
                                UIUtil.FontColor.BRIGHTER).getPreferredSize().width)
                        .max().orElseThrow();
                final int width = panel.getPreferredSize().width;
                assertTrue(language + ": " + width + " >= " + longestNoteInOneLine, width < longestNoteInOneLine);
                // about 70 characters of the small font to a line, far less than the 180 of the longest note
                assertTrue(language + ": " + width, width < longestNoteInOneLine * 2 / 3);
            } finally {
                configurable.disposeUIResources();
            }
        }
    }

    /// At the margin a note reads as one of the whole group: the one of a check box starts where its text does
    public void testTheNoteOfACheckBoxStartsWhereItsTextDoes() {
        final JCheckBox box = new JCheckBox("Option");
        box.setIcon(EmptyIcon.ICON_16);     // the look and feel of the tests has none
        final JComponent note = StauMetroConfigurable.noteOf(box, "settings.history.note");
        assertEquals(UIUtil.getCheckBoxTextHorizontalOffset(box), note.getInsets().left);
        assertTrue(note.getInsets().left > 0);
        assertEquals(1, UIUtil.findComponentsOfType(note, JLabel.class).size());
    }

    /// MTR-186: the note names the page as the Settings tree does, which shows it in the language of the IDE (the
    /// platform resolves the `key` of the extension in its bundle), not in the one of the plugin. The test IDE has no
    /// language pack, so it is in English: with the plugin in Spanish the note must still say Project, not Proyecto
    public void testTheNoteOfTheProjectPageNamesItAsTheSettingsTreeDoes() {
        final ConfigurableEP<Configurable> page = Configurable.PROJECT_CONFIGURABLE
                .getExtensions(ProjectManager.getInstance().getDefaultProject()).stream()
                .filter(ep -> "stau.metro.settings.project".equals(ep.id)).findFirst().orElseThrow();
        final String inTheTree = page.getDisplayName();
        assertEquals("Project", inTheTree);
        for (final PluginLanguage language : List.of(PluginLanguage.EN, PluginLanguage.ES)) {
            config.setLanguage(language);
            final StauMetroConfigurable configurable = new StauMetroConfigurable();
            try {
                final String notes = UIUtil.findComponentsOfType(configurable.createComponent(), JBLabel.class)
                        .stream().map(JLabel::getText).collect(Collectors.joining("\n"));
                assertTrue(language + ": " + notes, notes.contains("in Stau Metro | " + inTheTree + ".")
                        || notes.contains("en Stau Metro | " + inTheTree + "."));
                assertFalse(language + ": " + notes, notes.contains("Stau Metro | Proyecto"));
                assertFalse(language + ": " + notes, notes.contains("{0}"));
            } finally {
                configurable.disposeUIResources();
            }
        }
    }

    public void testTheHelpOfThePageIsThatOfThePlugin() {
        assertEquals(UserHelp.SETTINGS, new StauMetroConfigurable().getHelpTopic());
        assertEquals(UserHelp.SETTINGS, new ProjectRunSettingsConfigurable(getProject()).getHelpTopic());
    }

    // The hints and the inspection have their options in the pages of the platform, and the server that offers the
    // tools for an assistant has its own: these are their ids
    public void testThePageLinksToThoseOfTheMetricsInTheEditorAndOfTheServer() {
        final Set<String> pages = Stream.concat(
                        Configurable.APPLICATION_CONFIGURABLE.getExtensionList().stream(),
                        Configurable.PROJECT_CONFIGURABLE.getExtensions(getProject()).stream())
                .map(ep -> ep.id).collect(Collectors.toSet());
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            final List<String> linked = UIUtil.findComponentsOfType(configurable.createComponent(),
                    SettingsPageLink.class).stream().map(SettingsPageLink::pageId).toList();
            assertEquals(List.of(StauMetroConfigurable.HINTS_PAGE, StauMetroConfigurable.INSPECTIONS_PAGE,
                    AssistantTools.SETTINGS_PAGE), linked);
            assertTrue(pages.toString(), pages.containsAll(linked));
        } finally {
            configurable.disposeUIResources();
        }
    }

    /// The link selects the page in the dialog it is in, and is hidden in one without that page, as that of the
    /// settings for new projects may be
    public void testALinkSelectsItsPageAndIsHiddenWithoutIt() {
        HeadlessDataManager.fallbackToProductionDataManager(getTestRootDisposable());
        final SettingsPageLink link = new SettingsPageLink("Configure", "a.page");
        final Dialog dialog = new Dialog(new Page("a.page"));
        dialog.add(link);
        link.hideWithoutPage();
        assertTrue(link.isVisible());
        link.doClick();
        assertEquals("a.page", dialog.selected);

        final Dialog without = new Dialog(new Page("another.page"));
        without.add(link);
        link.hideWithoutPage();
        assertFalse(link.isVisible());
    }

    private static final class Dialog extends JPanel implements UiDataProvider {

        private final Settings settings;
        private String selected = null;

        Dialog(Page page) {
            settings = new Settings(List.of(new ConfigurableGroup() {
                @Override
                public String getDisplayName() {
                    return "All";
                }

                @Override
                public Configurable @NotNull [] getConfigurables() {
                    return new Configurable[]{page};
                }
            })) {
                @Override
                protected @NotNull Promise<? super Object> selectImpl(Configurable configurable) {
                    selected = ((Page) configurable).getId();
                    return Promises.resolvedPromise();
                }

                @Override
                protected Configurable getConfigurableWithInitializedUiComponentImpl(
                        @NotNull Configurable configurable, boolean initialize) {
                    return configurable;
                }

                @Override
                protected void checkModifiedImpl(@NotNull Configurable configurable) {
                }

                @Override
                protected void setSearchText(String search) {
                }
            };
        }

        @Override
        public void uiDataSnapshot(@NotNull DataSink sink) {
            sink.set(Settings.KEY, settings);
        }
    }

    private record Page(String getId) implements SearchableConfigurable {

        @Override
        public String getDisplayName() {
            return getId;
        }

        @Override
        public JComponent createComponent() {
            return new JPanel();
        }

        @Override
        public boolean isModified() {
            return false;
        }

        @Override
        public void apply() {
        }
    }

    /// The four options that a project can share are together, and what applies to all is said once
    public void testTheOptionsAreInGroupsAndTheNextRunIsSaidOnce() {
        new FakeCommitCountProvider(Map.of()).install(getTestRootDisposable());
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            final JComponent panel = configurable.createComponent();
            final List<String> texts = UIUtil.uiTraverser(panel).filter(JComponent.class).toList().stream()
                    .map(each -> each instanceof TitledSeparator separator ? "== " + separator.getText()
                            : each instanceof JCheckBox box ? box.getText() : null)
                    .filter(Objects::nonNull).toList();
            assertEquals(List.of("== Measurement options", "Measure generated code", "Measure Kotlin scripts (.kts)",
                    "Include Gradle scripts (.gradle.kts)",
                    "Measure Kotlin of other platforms (common, JS, Wasm, native)", "== Metrics in the editor",
                    "Only new code: show only the classes and methods that you have changed",
                    "Check metrics before each commit",
                    "== History of runs", "Save every run in the history of the project", "== Hot spots",
                    "Mark hot spots in the Project view",
                    "Count the commits that changed the files of the hot spots", "== AI assistants"), texts);
            final long next = UIUtil.findComponentsOfType(panel, JBLabel.class).stream()
                    .filter(label -> label.getText().contains("next metrics run")).count();
            assertEquals(1, next);
        } finally {
            configurable.disposeUIResources();
        }
    }

    public void testApplyChangesThePluginLanguageWithoutRestart() {
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            configurable.createComponent();
            configurable.reset();
            assertFalse(configurable.isModified());
            assertEquals("Complexity metrics", PrebuiltMetricProfile.nameFor("complexity"));

            configurable.selectLanguage(PluginLanguage.ES);
            assertTrue(configurable.isModified());
            configurable.apply();

            assertEquals(PluginLanguage.ES, config.getLanguage());
            assertFalse(configurable.isModified());
            assertEquals("Métricas de complejidad", PrebuiltMetricProfile.nameFor("complexity"));
            assertEquals("Todas las métricas", MetroBundle.message("ui.tree.root"));
        } finally {
            configurable.disposeUIResources();
        }
    }

    // The tab of the current file says whether a run measures a generated one
    public void testTheOptionOfTheGeneratedCodeRefreshesTheEditor() {
        final boolean before = config.isIncludeGeneratedCode();
        final int[] refreshes = new int[1];
        getProject().getMessageBus().connect(getTestRootDisposable())
                .subscribe(FileMetricsListener.TOPIC, () -> refreshes[0]++);
        config.setLanguage(PluginLanguage.EN);
        final StauMetroConfigurable configurable = new StauMetroConfigurable();
        try {
            final JCheckBox box = UIUtil.findComponentsOfType(configurable.createComponent(), JCheckBox.class).stream()
                    .filter(each -> each.getText().contains("generated")).findFirst().orElseThrow();
            configurable.reset();
            configurable.apply();
            UIUtil.dispatchAllInvocationEvents();
            assertEquals("nothing changed", 0, refreshes[0]);

            box.setSelected(!before);
            configurable.apply();
            UIUtil.dispatchAllInvocationEvents();
            assertEquals(!before, config.isIncludeGeneratedCode());
            assertTrue(refreshes[0] > 0);
        } finally {
            config.setIncludeGeneratedCode(before);
            configurable.disposeUIResources();
        }
    }
}
