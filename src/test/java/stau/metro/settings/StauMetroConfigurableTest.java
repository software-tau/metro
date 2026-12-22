package stau.metro.settings;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableEP;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.components.JBLabel;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.util.ui.UIUtil;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.PluginLanguage;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.testutil.FakeCommitCountProvider;

import javax.swing.*;
import java.util.List;
import java.util.Map;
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
                                "settings.project.view.hot.spots.note", "settings.commits.note",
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
                assertTrue(language + ": " + notes, notes.contains("in Stau Metro | " + inTheTree + ";")
                        || notes.contains("en Stau Metro | " + inTheTree + ";"));
                assertFalse(language + ": " + notes, notes.contains("Stau Metro | Proyecto"));
                assertFalse(language + ": " + notes, notes.contains("{0}"));
            } finally {
                configurable.disposeUIResources();
            }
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
}
