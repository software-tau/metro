package stau.metro.settings;

import com.intellij.openapi.components.RoamingType;
import com.intellij.openapi.components.State;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.util.xmlb.XmlSerializer;
import junit.framework.TestCase;
import stau.metro.core.MetricLevel;
import stau.metro.export.CsvOptions;
import stau.metro.export.CsvSeparator;
import stau.metro.export.ExportFormat;
import stau.metro.i18n.PluginLanguage;
import stau.metro.profile.MetricsProfile;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

public class StauMetroConfigStateTest extends TestCase {

    // The saved settings must not move when the class is renamed
    public void testStateKeepsItsStorageName() {
        final State state = StauMetroConfig.class.getAnnotation(State.class);
        assertNotNull(state);
        assertEquals("StauMetro", state.name());
        assertEquals(1, state.storages().length);
        assertEquals("stau-metro.xml", state.storages()[0].value());
        assertEquals(RoamingType.DISABLED, state.storages()[0].roamingType());
    }

    // getState makes its own snapshot under the lock: the platform may read it in a background thread. The attribute
    // is deprecated, so it is read by reflection, only to see that the annotation keeps its default.
    public void testTheStateIsNotReadInTheEdt() throws ReflectiveOperationException {
        final State state = StauMetroConfig.class.getAnnotation(State.class);
        assertNotNull(state);
        final Method attribute = State.class.getMethod("getStateRequiresEdt");
        assertEquals(Boolean.FALSE, attribute.getDefaultValue());
        assertEquals(attribute.getDefaultValue(), attribute.invoke(state));
    }

    public void testGetStateIsASnapshot() throws ReflectiveOperationException {
        final StauMetroConfig config = newConfig();
        final MetricsProfile first = new MetricsProfile("first", List.of());
        config.getDisplaySpecification(first).getSpecification(MetricLevel.METHOD).setSortColumn(1);

        final StauMetroConfig state = config.getState();
        final String saved = xml(state);
        config.setAutoscroll(true);
        config.getDisplaySpecification(first).getSpecification(MetricLevel.METHOD).setSortColumn(2);
        config.getDisplaySpecification(new MetricsProfile("second", List.of()));

        assertEquals(saved, xml(state));
        assertNotSame(config, state);
        assertNotSame(config.getDisplaySpecification(first), state.getDisplaySpecification(first));
        assertNotSame(config.getDisplaySpecification(first).getSpecification(MetricLevel.METHOD),
                state.getDisplaySpecification(first).getSpecification(MetricLevel.METHOD));
    }

    // The file saved by earlier builds must still be read, and the platform rewrites it only when it changes. The
    // options of the CSV export and then the Kotlin ones come after the existing ones, and a file without them loads
    // with their defaults.
    public void testTheSavedXmlDoesNotChange() throws ReflectiveOperationException {
        final StauMetroConfig config = newConfig();
        config.setSelectedProfile("first");
        config.setSelectedProfilePrebuilt(true);
        config.setAutoscroll(true);
        config.setGroupMetricsByAspect(false);
        config.setShowOnlyWarnings(true);
        config.setIncludeGeneratedCode(true);
        config.setLanguage(PluginLanguage.ES);
        config.setMeasureKotlinScripts(true);
        config.setMeasureGradleScripts(false);
        config.setMeasureOtherKotlinPlatforms(true);
        config.setMarkHotSpotsInProjectView(true);
        config.setCurrentFileInCodeOrder(true);
        final MetricTableSpecification method =
                config.getDisplaySpecification(new MetricsProfile("first", List.of())).getSpecification(MetricLevel.METHOD);
        method.setSortColumn(2);
        method.setAscending(false);
        method.setSortColumnId("method.cc");
        method.setColumnOrder(List.of("@element", "method.cc", "method.loc"));
        method.setColumnWidths(List.of(300, 61, 62));
        config.getDisplaySpecification(new MetricsProfile("second", List.of())).getSpecification(MetricLevel.CLASS)
                .setColumnOrder(List.of("@element"));

        assertEquals(EXPECTED_XML, xml(config.getState()));
    }

    // The platform saves in a background thread while the interface changes the layouts in the EDT
    public void testSavingWhileTheEdtChangesTheLayouts() throws Exception {
        final StauMetroConfig config = newConfig();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread saver = new Thread(() -> {
            try {
                for (int i = 0; i < 2000; i++) {
                    xml(config.getState());
                }
            } catch (Throwable e) {
                failure.set(e);
            }
        });
        saver.start();
        int i = 0;
        while (saver.isAlive()) {
            final MetricsProfile profile = new MetricsProfile("p" + (i % 10), List.of());
            final MetricTableSpecification table = config.getDisplaySpecification(profile)
                    .getSpecification(MetricLevel.values()[i % MetricLevel.values().length]);
            table.setSortColumn(i);
            table.setColumnOrder(List.of("@element", "c" + i));
            table.setColumnWidths(List.of(i, i + 1));
            if (i % 3 == 0) {
                config.removeDisplaySpecification(new MetricsProfile("p" + ((i + 5) % 10), List.of()));
            }
            i++;
        }
        saver.join();
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
    }

    public void testLoadStateCopiesTheState() throws ReflectiveOperationException {
        final StauMetroConfig other = newConfig();
        final MetricsProfile first = new MetricsProfile("first", List.of());
        other.getDisplaySpecification(first).getSpecification(MetricLevel.METHOD).setSortColumn(1);
        final StauMetroConfig config = newConfig();

        config.loadState(other);
        final String loaded = xml(config);
        other.setAutoscroll(true);
        other.getDisplaySpecification(first).getSpecification(MetricLevel.METHOD).setSortColumn(2);
        other.getDisplaySpecification(new MetricsProfile("second", List.of()));

        assertEquals(loaded, xml(config));
    }

    // Layouts saved under the bare name or id move to the prefixed key the first time they are read
    public void testLegacyLayoutsMoveToThePrefixedKey() throws Exception {
        final StauMetroConfig config = newConfig();
        config.loadState(XmlSerializer.deserialize(JDOMUtil.load(legacyXml("complexity", "mine")),
                StauMetroConfig.class));

        assertEquals(3, config.getDisplaySpecification(prebuilt("complexity"), name -> false)
                .getSpecification(MetricLevel.METHOD).getSortColumn());
        assertEquals(3, config.getDisplaySpecification(new MetricsProfile("mine", List.of()), name -> true)
                .getSpecification(MetricLevel.METHOD).getSortColumn());
        final String saved = xml(config.getState());
        assertTrue(saved, saved.contains("name=\"builtin:complexity\""));
        assertTrue(saved, saved.contains("name=\"user:mine\""));
        assertFalse(saved, saved.contains("name=\"complexity\""));
        assertFalse(saved, saved.contains("name=\"mine\""));
    }

    // With a user profile named like the prebuilt id, the old layout is the user's, not the prebuilt one's
    public void testLegacyLayoutGoesToTheUserProfileWhenOneHasTheName() throws Exception {
        final StauMetroConfig config = newConfig();
        config.loadState(XmlSerializer.deserialize(JDOMUtil.load(legacyXml("complexity")), StauMetroConfig.class));

        assertEquals(0, config.getDisplaySpecification(prebuilt("complexity"), name -> true)
                .getSpecification(MetricLevel.METHOD).getSortColumn());
        assertEquals(3, config.getDisplaySpecification(new MetricsProfile("complexity", List.of()), name -> true)
                .getSpecification(MetricLevel.METHOD).getSortColumn());
    }

    // A user profile named like a prebuilt id has a layout of its own, and removing it leaves the prebuilt one
    public void testUserProfileNamedLikeAPrebuiltOneHasItsOwnLayout() throws ReflectiveOperationException {
        final StauMetroConfig config = newConfig();
        final MetricsProfile builtin = prebuilt("complexity");
        final MetricsProfile user = new MetricsProfile("complexity", List.of());
        config.getDisplaySpecification(builtin, name -> false).getSpecification(MetricLevel.METHOD).setSortColumn(1);
        config.getDisplaySpecification(user, name -> true).getSpecification(MetricLevel.METHOD).setSortColumn(2);

        config.removeDisplaySpecification(user);

        assertEquals(1, config.getDisplaySpecification(builtin, name -> true)
                .getSpecification(MetricLevel.METHOD).getSortColumn());
        assertEquals(0, config.getDisplaySpecification(user, name -> true)
                .getSpecification(MetricLevel.METHOD).getSortColumn());
    }

    private static MetricsProfile prebuilt(String id) {
        final MetricsProfile profile = new MetricsProfile("Prebuilt " + id, List.of());
        profile.setPrebuiltId(id);
        return profile;
    }

    // Settings as the versions before the prefixes saved them: a method layout sorted by column 3, under each key
    private static String legacyXml(String... keys) {
        final StringBuilder xml = new StringBuilder("<StauMetroConfig><layout>");
        for (String key : keys) {
            xml.append("<profile name=\"").append(key).append("\"><metrics_layout><tables><table category=\"Method\">")
                    .append("<table_layout sort_column=\"3\" ascending=\"true\"><column_order><c>@element</c>")
                    .append("</column_order><column_widths /></table_layout></table></tables></metrics_layout>")
                    .append("</profile>");
        }
        return xml.append("</layout></StauMetroConfig>").toString();
    }

    // MTR-159: the scale the widths were taken at is saved with them; a layout without one loads as not having it
    public void testTheScaleOfTheWidthsIsSavedWithThem() throws Exception {
        final StauMetroConfig config = newConfig();
        final MetricsProfile profile = new MetricsProfile("first", List.of());
        final MetricTableSpecification table = config.getDisplaySpecification(profile).getSpecification(MetricLevel.METHOD);
        table.setColumns(List.of("@element", "method.cc"), List.of(300, 61), 1.5f);

        final StauMetroConfig loaded = newConfig();
        loaded.loadState(XmlSerializer.deserialize(JDOMUtil.load(xml(config.getState())), StauMetroConfig.class));

        final MetricTableSpecification after = loaded.getDisplaySpecification(profile).getSpecification(MetricLevel.METHOD);
        assertEquals(1.5f, after.getColumnWidthScale());
        assertEquals(List.of(300, 61), after.getColumnWidths());
        final StauMetroConfig legacy = newConfig();
        legacy.loadState(XmlSerializer.deserialize(JDOMUtil.load(legacyXml("builtin:complexity")), StauMetroConfig.class));
        assertEquals(0f, legacy.getDisplaySpecification(prebuilt("complexity"), name -> false)
                .getSpecification(MetricLevel.METHOD).getColumnWidthScale());
    }

    // The hidden columns are saved with the layout of the table of a profile, and a layout that hides none saves as before
    public void testHiddenColumnsAreSavedWithTheLayoutOfTheTable() throws Exception {
        final StauMetroConfig config = newConfig();
        final MetricsProfile profile = new MetricsProfile("first", List.of());
        final MetricTableSpecification table =
                config.getDisplaySpecification(profile).getSpecification(MetricLevel.METHOD);
        assertFalse(xml(config), xml(config).contains("hidden_column"));

        table.setHiddenColumns(List.of("method.loc", "method.nbd"));
        final String saved = xml(config);

        assertTrue(saved, saved.contains("<hidden_column>method.loc</hidden_column>"));
        final StauMetroConfig loaded = XmlSerializer.deserialize(JDOMUtil.load(saved), StauMetroConfig.class);
        assertEquals(List.of("method.loc", "method.nbd"), loaded.getDisplaySpecification(profile, name -> true)
                .getSpecification(MetricLevel.METHOD).getHiddenColumns());
        assertEquals(saved, xml(config.getState()));

        table.reset();
        assertEquals(List.of(), table.getHiddenColumns());
        assertFalse(xml(config), xml(config).contains("hidden_column"));
    }

    // A language the plugin does not know (a newer version, a hand-edited file) loads as null: it falls back to AUTO
    public void testAnUnknownLanguageLoadsAsAuto() throws Exception {
        final StauMetroConfig saved = XmlSerializer.deserialize(JDOMUtil.load(
                "<StauMetroConfig><option name=\"language\" value=\"FR\" /></StauMetroConfig>"), StauMetroConfig.class);
        final StauMetroConfig config = newConfig();
        config.setLanguage(PluginLanguage.ES);
        config.loadState(saved);
        assertEquals(PluginLanguage.AUTO, config.getLanguage());
    }

    // A file saved before the option existed leaves generated code out, the default
    public void testAFileWithoutTheGeneratedCodeOptionLeavesGeneratedCodeOut() throws Exception {
        final StauMetroConfig saved = XmlSerializer.deserialize(JDOMUtil.load(
                "<StauMetroConfig><option name=\"autoscroll\" value=\"true\" /></StauMetroConfig>"),
                StauMetroConfig.class);
        final StauMetroConfig config = newConfig();
        config.setIncludeGeneratedCode(true);
        config.loadState(saved);
        assertFalse(config.isIncludeGeneratedCode());
        assertTrue(config.isAutoscroll());
    }

    // A file saved before the Kotlin options existed measures what it measured: no scripts, no other platforms
    public void testAFileWithoutTheKotlinOptionsMeasuresNeitherScriptsNorOtherPlatforms() throws Exception {
        final StauMetroConfig saved = XmlSerializer.deserialize(JDOMUtil.load(
                "<StauMetroConfig><option name=\"includeGeneratedCode\" value=\"true\" /></StauMetroConfig>"),
                StauMetroConfig.class);
        final StauMetroConfig config = newConfig();
        config.setMeasureKotlinScripts(true);
        config.setMeasureGradleScripts(true);
        config.setMeasureOtherKotlinPlatforms(true);
        config.loadState(saved);
        assertFalse(config.isMeasureKotlinScripts());
        assertFalse(config.isMeasureGradleScripts());
        assertFalse(config.isMeasureOtherKotlinPlatforms());
        assertTrue(config.isIncludeGeneratedCode());
    }

    public void testTheKotlinOptionsAreOffByDefaultAndSurviveASave() throws Exception {
        final StauMetroConfig config = newConfig();
        assertFalse(config.isMeasureKotlinScripts());
        assertFalse(config.isMeasureGradleScripts());
        assertFalse(config.isMeasureOtherKotlinPlatforms());
        config.setMeasureGradleScripts(true);
        config.setMeasureOtherKotlinPlatforms(true);
        final StauMetroConfig reloaded = newConfig();
        reloaded.loadState(XmlSerializer.deserialize(JDOMUtil.load(xml(config.getState())), StauMetroConfig.class));
        assertFalse(reloaded.isMeasureKotlinScripts());
        assertTrue(reloaded.isMeasureGradleScripts());
        assertTrue(reloaded.isMeasureOtherKotlinPlatforms());
    }

    // MTR-167: the marks of the Project view are off by default, also for a file saved before the option existed
    public void testTheProjectViewMarksAreOffByDefaultAndSurviveASave() throws Exception {
        final StauMetroConfig config = newConfig();
        assertFalse(config.isMarkHotSpotsInProjectView());
        config.setMarkHotSpotsInProjectView(true);
        final StauMetroConfig reloaded = newConfig();
        reloaded.loadState(XmlSerializer.deserialize(JDOMUtil.load(xml(config.getState())), StauMetroConfig.class));
        assertTrue(reloaded.isMarkHotSpotsInProjectView());

        reloaded.loadState(XmlSerializer.deserialize(JDOMUtil.load(
                "<StauMetroConfig><option name=\"autoscroll\" value=\"true\" /></StauMetroConfig>"),
                StauMetroConfig.class));
        assertFalse(reloaded.isMarkHotSpotsInProjectView());
    }

    // The export dialog offers again what the last export used, and today's behavior is the default
    public void testTheCsvOptionsAreRememberedAndDefaultToTodaysExport() throws Exception {
        final StauMetroConfig config = newConfig();
        assertEquals(CsvOptions.DEFAULT, config.lastCsvOptions());
        assertEquals(new CsvOptions(CsvSeparator.COMMA, false, true), config.lastCsvOptions());

        final CsvOptions chosen = new CsvOptions(CsvSeparator.SEMICOLON, true, false);
        config.rememberCsvOptions(chosen);
        final String saved = xml(config.getState());
        assertEquals(chosen, config.getState().lastCsvOptions());

        final StauMetroConfig reloaded = newConfig();
        reloaded.loadState(XmlSerializer.deserialize(JDOMUtil.load(saved), StauMetroConfig.class));
        assertEquals(chosen, reloaded.lastCsvOptions());
    }

    // A file saved before the options existed
    public void testAFileWithoutCsvOptionsLoadsTheDefaults() throws Exception {
        final StauMetroConfig saved = XmlSerializer.deserialize(JDOMUtil.load(
                "<StauMetroConfig><option name=\"language\" value=\"ES\" /></StauMetroConfig>"),
                StauMetroConfig.class);
        final StauMetroConfig config = newConfig();
        config.rememberCsvOptions(new CsvOptions(CsvSeparator.TAB, true, false));
        config.loadState(saved);
        assertEquals(CsvOptions.DEFAULT, config.lastCsvOptions());
    }

    public void testAnUnknownCsvSeparatorLoadsAsAComma() throws Exception {
        final StauMetroConfig saved = XmlSerializer.deserialize(JDOMUtil.load(
                "<StauMetroConfig><option name=\"csvSeparator\" value=\"PIPE\" /></StauMetroConfig>"),
                StauMetroConfig.class);
        final StauMetroConfig config = newConfig();
        config.rememberCsvOptions(new CsvOptions(CsvSeparator.TAB, false, true));
        config.loadState(saved);
        assertEquals(CsvSeparator.COMMA, config.lastCsvOptions().separator());
    }

    // CMP-04: the next export starts with the format of the last one
    public void testTheFormatOfTheLastExportIsSaved() throws Exception {
        final StauMetroConfig config = newConfig();
        assertEquals(ExportFormat.HTML, config.lastExportFormat());

        config.rememberExportFormat(ExportFormat.CODE_QUALITY);
        final StauMetroConfig reloaded = newConfig();
        reloaded.loadState(XmlSerializer.deserialize(XmlSerializer.serialize(config), StauMetroConfig.class));

        assertEquals(ExportFormat.CODE_QUALITY, reloaded.lastExportFormat());
    }

    public void testAnUnknownExportFormatLoadsAsCsv() throws Exception {
        final StauMetroConfig saved = XmlSerializer.deserialize(JDOMUtil.load(
                "<StauMetroConfig><option name=\"exportFormat\" value=\"PARQUET\" /></StauMetroConfig>"),
                StauMetroConfig.class);
        final StauMetroConfig config = newConfig();
        config.rememberExportFormat(ExportFormat.HTML);
        config.loadState(saved);
        assertEquals(ExportFormat.HTML, config.lastExportFormat());
    }

    // MTR-82: every run is saved in the history by default, and the history keeps 20 runs
    public void testTheHistoryIsOnWithTwentyRunsByDefaultAndItsOptionsAreSaved() throws Exception {
        final StauMetroConfig config = newConfig();
        assertTrue(config.isSaveHistory());
        assertEquals(20, config.getHistoryLimit());

        config.setSaveHistory(false);
        config.setHistoryLimit(5);
        final StauMetroConfig reloaded = newConfig();
        reloaded.loadState(XmlSerializer.deserialize(JDOMUtil.load(xml(config.getState())), StauMetroConfig.class));
        assertFalse(reloaded.isSaveHistory());
        assertEquals(5, reloaded.getHistoryLimit());
    }

    // A hand-edited file may hold any number: the limit stays within what the settings accept
    public void testTheHistoryLimitStaysInItsRange() throws Exception {
        final StauMetroConfig saved = XmlSerializer.deserialize(JDOMUtil.load(
                "<StauMetroConfig><option name=\"historyLimit\" value=\"0\" /></StauMetroConfig>"),
                StauMetroConfig.class);
        final StauMetroConfig config = newConfig();
        config.loadState(saved);
        assertEquals(StauMetroConfig.MIN_HISTORY_LIMIT, config.getHistoryLimit());
        config.setHistoryLimit(100_000);
        assertEquals(StauMetroConfig.MAX_HISTORY_LIMIT, config.getHistoryLimit());
    }

    // MTR-194: the commits of the last 12 months are counted by default
    public void testTheCommitsOfAYearAreCountedByDefaultAndTheOptionsAreSaved() throws Exception {
        final StauMetroConfig config = newConfig();
        assertTrue(config.isCountCommits());
        assertEquals(12, config.getCommitMonths());

        config.setCountCommits(false);
        config.setCommitMonths(6);
        final StauMetroConfig reloaded = newConfig();
        reloaded.loadState(XmlSerializer.deserialize(JDOMUtil.load(xml(config.getState())), StauMetroConfig.class));
        assertFalse(reloaded.isCountCommits());
        assertEquals(6, reloaded.getCommitMonths());
    }

    public void testTheSortOfTheSummaryIsSaved() throws Exception {
        final StauMetroConfig config = newConfig();
        assertEquals("", config.getSummarySort());
        config.setSummarySort("priority:desc,element:asc");

        final StauMetroConfig reloaded = newConfig();
        reloaded.loadState(XmlSerializer.deserialize(JDOMUtil.load(xml(config.getState())), StauMetroConfig.class));

        assertEquals("priority:desc,element:asc", reloaded.getSummarySort());
    }

    public void testTheGroupsOfTheSummaryAreOffAtFirstAndSaved() throws Exception {
        final StauMetroConfig config = newConfig();
        assertFalse(config.isGroupByPackage());
        config.setGroupByPackage(true);

        final StauMetroConfig reloaded = newConfig();
        reloaded.loadState(XmlSerializer.deserialize(JDOMUtil.load(xml(config.getState())), StauMetroConfig.class));

        assertTrue(reloaded.isGroupByPackage());
    }

    public void testTheMonthsOfCommitsStayInTheirRange() throws Exception {
        final StauMetroConfig config = newConfig();
        config.loadState(XmlSerializer.deserialize(JDOMUtil.load(
                "<StauMetroConfig><option name=\"commitMonths\" value=\"-3\" /></StauMetroConfig>"),
                StauMetroConfig.class));
        assertEquals(StauMetroConfig.MIN_COMMIT_MONTHS, config.getCommitMonths());
        config.setCommitMonths(100_000);
        assertEquals(StauMetroConfig.MAX_COMMIT_MONTHS, config.getCommitMonths());
    }

    // The constructor is private: the configuration is an application service, but these tests need instances of
    // their own
    private static StauMetroConfig newConfig() throws ReflectiveOperationException {
        final Constructor<StauMetroConfig> constructor = StauMetroConfig.class.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }

    private static String xml(StauMetroConfig state) {
        return JDOMUtil.write(XmlSerializer.serialize(state));
    }

    // Serialized by the code of main at 046f75b, which returned the live state from getState, with the options added
    // since (includeGeneratedCode, the CSV export, the Kotlin ones, those of the history of the runs and the marks of
    // the Project view, after the existing ones)
    private static final String EXPECTED_XML = """
            <StauMetroConfig>
              <option name="selectedProfilePrebuilt" value="true" />
              <layout>
                <profile name="user:first">
                  <metrics_layout>
                    <tables>
                      <table category="Method">
                        <table_layout sort_column="2" ascending="false" sort_column_id="method.cc">
                          <column_order>
                            <c>@element</c>
                            <c>method.cc</c>
                            <c>method.loc</c>
                          </column_order>
                          <column_widths>
                            <w>300</w>
                            <w>61</w>
                            <w>62</w>
                          </column_widths>
                        </table_layout>
                      </table>
                    </tables>
                  </metrics_layout>
                </profile>
                <profile name="user:second">
                  <metrics_layout>
                    <tables>
                      <table category="Class">
                        <table_layout sort_column="0" ascending="true">
                          <column_order>
                            <c>@element</c>
                          </column_order>
                          <column_widths />
                        </table_layout>
                      </table>
                    </tables>
                  </metrics_layout>
                </profile>
              </layout>
              <option name="selectedProfile" value="first" />
              <option name="prebuilt" value="true" />
              <option name="selectedInProject" value="false" />
              <option name="autoscroll" value="true" />
              <option name="groupMetricsByAspect" value="false" />
              <option name="showOnlyWarnings" value="true" />
              <option name="includeGeneratedCode" value="true" />
              <option name="language" value="ES" />
              <option name="csvSeparator" value="COMMA" />
              <option name="csvBom" value="false" />
              <option name="csvMetricIds" value="true" />
              <option name="saveHistory" value="true" />
              <option name="historyLimit" value="20" />
              <option name="measureKotlinScripts" value="true" />
              <option name="measureGradleScripts" value="false" />
              <option name="measureOtherKotlinPlatforms" value="true" />
              <option name="markHotSpotsInProjectView" value="true" />
              <option name="countCommits" value="true" />
              <option name="commitMonths" value="12" />
              <option name="summarySort" value="" />
              <option name="exportFormat" value="HTML" />
              <option name="currentFileInCodeOrder" value="true" />
              <option name="currentFileEveryMetric" value="false" />
              <option name="groupByPackage" value="false" />
              <option name="lastVersion" value="" />
              <option name="onlyNewCode" value="false" />
              <option name="checkBeforeCommit" value="false" />
            </StauMetroConfig>""";
}
