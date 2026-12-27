package stau.metro.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.RoamingType;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.annotations.Transient;
import com.intellij.util.xmlb.annotations.XMap;
import org.jetbrains.annotations.NotNull;
import stau.metro.export.CsvOptions;
import stau.metro.export.CsvSeparator;
import stau.metro.export.ExportFormat;
import stau.metro.i18n.PluginLanguage;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.update.PluginUpdate;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/// The settings of the plugin. The interface changes them in the EDT (the layouts of the tables, above all, which it
/// keeps and changes later), and the platform saves them in a background thread. So the whole tree of settings, this
/// class, [MetricDisplaySpecification] and [MetricTableSpecification], is guarded by [#LOCK], and [#getState] returns
/// a deep copy made under it, which nobody else touches. Only [#getLanguage] and [#isMarkHotSpotsInProjectView] are
/// read without the lock, from any thread and often, so they are volatile.
@State(name = "StauMetro", storages = @Storage(value = "stau-metro.xml", roamingType = RoamingType.DISABLED))
@Service
public final class StauMetroConfig implements PersistentStateComponent<StauMetroConfig> {

    /// The lock of the whole tree of settings. Static: the service has one instance, and the deserializer creates the
    /// layouts with their empty constructors, with no way to hand them a reference.
    static final Object LOCK = new Object();

    private static final String BUILTIN_PREFIX = "builtin:";
    private static final String USER_PREFIX = "user:";
    private static final String PROJECT_PREFIX = "project:";

    private StauMetroConfig() {
    }

    @XMap(propertyElementName = "layout", entryTagName = "profile", keyAttributeName = "name")
    private final Map<String, MetricDisplaySpecification> displaySpecifications = new HashMap<>();

    public String selectedProfile = "";

    public boolean prebuilt = false;

    /// Whether [#selectedProfile] names a project profile, in the project that selects it.
    public boolean selectedInProject = false;

    public boolean autoscroll = false;

    public boolean groupMetricsByAspect = true;

    public boolean showOnlyWarnings = false;

    /// Whether a run measures generated code too: the files under a source root marked as generated and the files
    /// whose classes are annotated with `@Generated` (see `stau.metro.run.GeneratedCode`). Off by default.
    public boolean includeGeneratedCode = false;

    public volatile PluginLanguage language = PluginLanguage.AUTO;

    public CsvSeparator csvSeparator = CsvOptions.DEFAULT.separator();

    public boolean csvBom = CsvOptions.DEFAULT.bom();

    public boolean csvMetricIds = CsvOptions.DEFAULT.metricIds();

    /// How many runs the history of a project keeps by default, and the range the settings accept.
    public static final int DEFAULT_HISTORY_LIMIT = 20;
    public static final int MIN_HISTORY_LIMIT = 1;
    public static final int MAX_HISTORY_LIMIT = 500;

    /// Whether every run is saved in the history of its project (see `stau.metro.run.RunHistory`). On by default.
    public boolean saveHistory = true;

    /// How many runs the history of a project keeps; the oldest go first.
    public int historyLimit = DEFAULT_HISTORY_LIMIT;

    /// Whether a run measures Kotlin scripts (`.kts`) too, but for the Gradle ones, which [#measureGradleScripts]
    /// adds. Off by default. Saved after the older options, so that a file saved before keeps its order.
    public boolean measureKotlinScripts = false;

    /// Whether, with [#measureKotlinScripts] on, a run also measures the Gradle scripts (`*.gradle.kts`, such as
    /// `build.gradle.kts` and `settings.gradle.kts`). Off by default, and nothing without the scripts.
    public boolean measureGradleScripts = false;

    /// Whether a run measures the Kotlin of the modules of platforms other than the JVM too: the `commonMain`,
    /// `jsMain`, `wasmJsMain`, `iosMain`, `nativeMain`... source sets of a multiplatform project. Off by default.
    public boolean measureOtherKotlinPlatforms = false;

    /// Whether the Project view marks the files, folders, packages and modules with hot spots in the last run
    /// (`stau.metro.projectview`). Off by default. Read by the Project view for each node it shows, from any thread.
    public volatile boolean markHotSpotsInProjectView = false;

    /// The months of history whose commits the Summary counts by default, and the range the settings accept.
    public static final int DEFAULT_COMMIT_MONTHS = 12;
    public static final int MIN_COMMIT_MONTHS = 1;
    public static final int MAX_COMMIT_MONTHS = 120;

    /// Whether the Summary shows how many commits changed the file of each hot spot (`stau.metro.frequency`), in the
    /// projects with a version control system that can count them. On by default.
    public boolean countCommits = true;

    /// The months of history whose commits are counted.
    public int commitMonths = DEFAULT_COMMIT_MONTHS;

    /// The sort of the hot spots that the user chose last in a Summary, which the next results tab starts with: the
    /// names of its columns with their directions, as `stau.metro.ui.results.HotSpotSortKeys` writes them. Empty for
    /// the initial order.
    public String summarySort = "";

    /// The format of the last export of results, which the next one starts with.
    public ExportFormat exportFormat = ExportFormat.HTML;

    /// Whether the tab of the current file lists its elements in the order of the code, and not the worst first.
    public boolean currentFileInCodeOrder = false;

    /// Whether the tab of the current file shows the metrics without thresholds too.
    public boolean currentFileEveryMetric = false;

    /// Whether the Summary groups the hot spots by package. Off by default.
    public boolean groupByPackage = false;

    /// The last version of the plugin that ran in this IDE (`stau.metro.update.PluginUpdate`), or empty if it was one
    /// that did not keep it here.
    public String lastVersion = "";

    /// Whether the editor shows only the metrics of the code that changed: the hints, the inspection and the tab
    /// Current File
    public boolean onlyNewCode = false;

    /// Whether a commit checks that the metrics of the code that it changes do not get worse
    public boolean checkBeforeCommit = false;

    public static StauMetroConfig getInstance() {
        return ApplicationManager.getApplication().getService(StauMetroConfig.class);
    }

    public String getSelectedProfile() {
        synchronized (LOCK) {
            return selectedProfile;
        }
    }

    public void setSelectedProfile(String selectedProfile) {
        synchronized (LOCK) {
            this.selectedProfile = selectedProfile;
        }
    }

    public boolean isSelectedProfilePrebuilt() {
        synchronized (LOCK) {
            return prebuilt;
        }
    }

    public void setSelectedProfilePrebuilt(boolean prebuilt) {
        synchronized (LOCK) {
            this.prebuilt = prebuilt;
        }
    }

    // Transient: the field is the setting, the accessors are not a second one
    @Transient
    public boolean isSelectedProfileInProject() {
        synchronized (LOCK) {
            return selectedInProject;
        }
    }

    public void setSelectedProfileInProject(boolean selectedInProject) {
        synchronized (LOCK) {
            this.selectedInProject = selectedInProject;
        }
    }

    public boolean isAutoscroll() {
        synchronized (LOCK) {
            return autoscroll;
        }
    }

    public void setAutoscroll(boolean autoscroll) {
        synchronized (LOCK) {
            this.autoscroll = autoscroll;
        }
    }

    public boolean isGroupMetricsByAspect() {
        synchronized (LOCK) {
            return groupMetricsByAspect;
        }
    }

    public void setGroupMetricsByAspect(boolean groupMetricsByAspect) {
        synchronized (LOCK) {
            this.groupMetricsByAspect = groupMetricsByAspect;
        }
    }

    public boolean isShowOnlyWarnings() {
        synchronized (LOCK) {
            return showOnlyWarnings;
        }
    }

    public void setShowOnlyWarnings(boolean showOnlyWarnings) {
        synchronized (LOCK) {
            this.showOnlyWarnings = showOnlyWarnings;
        }
    }

    public boolean isIncludeGeneratedCode() {
        synchronized (LOCK) {
            return includeGeneratedCode;
        }
    }

    public void setIncludeGeneratedCode(boolean includeGeneratedCode) {
        synchronized (LOCK) {
            this.includeGeneratedCode = includeGeneratedCode;
        }
    }

    public boolean isSaveHistory() {
        synchronized (LOCK) {
            return saveHistory;
        }
    }

    public void setSaveHistory(boolean saveHistory) {
        synchronized (LOCK) {
            this.saveHistory = saveHistory;
        }
    }

    /// The number of runs the history of a project keeps, within the range the settings accept.
    public int getHistoryLimit() {
        synchronized (LOCK) {
            return clampHistoryLimit(historyLimit);
        }
    }

    public void setHistoryLimit(int historyLimit) {
        synchronized (LOCK) {
            this.historyLimit = clampHistoryLimit(historyLimit);
        }
    }

    @NotNull
    public String getLastVersion() {
        synchronized (LOCK) {
            return lastVersion;
        }
    }

    /// Changes the last version seen with no other change in between.
    ///
    /// @return the one before the change
    @NotNull
    public String updateLastVersion(@NotNull UnaryOperator<@NotNull String> change) {
        synchronized (LOCK) {
            final String before = lastVersion;
            lastVersion = change.apply(before);
            return before;
        }
    }

    // A hand-edited file may hold any number
    private static int clampHistoryLimit(int limit) {
        return Math.max(MIN_HISTORY_LIMIT, Math.min(MAX_HISTORY_LIMIT, limit));
    }

    public boolean isCountCommits() {
        synchronized (LOCK) {
            return countCommits;
        }
    }

    public void setCountCommits(boolean countCommits) {
        synchronized (LOCK) {
            this.countCommits = countCommits;
        }
    }

    /// The months of history whose commits are counted, within the range the settings accept.
    public int getCommitMonths() {
        synchronized (LOCK) {
            return clampCommitMonths(commitMonths);
        }
    }

    public void setCommitMonths(int commitMonths) {
        synchronized (LOCK) {
            this.commitMonths = clampCommitMonths(commitMonths);
        }
    }

    @NotNull
    public String getSummarySort() {
        synchronized (LOCK) {
            return summarySort;
        }
    }

    public void setSummarySort(@NotNull String summarySort) {
        synchronized (LOCK) {
            this.summarySort = summarySort;
        }
    }

    public boolean isGroupByPackage() {
        synchronized (LOCK) {
            return groupByPackage;
        }
    }

    public void setGroupByPackage(boolean groupByPackage) {
        synchronized (LOCK) {
            this.groupByPackage = groupByPackage;
        }
    }

    // A hand-edited file may hold any number
    private static int clampCommitMonths(int months) {
        return Math.max(MIN_COMMIT_MONTHS, Math.min(MAX_COMMIT_MONTHS, months));
    }

    public boolean isMeasureKotlinScripts() {
        synchronized (LOCK) {
            return measureKotlinScripts;
        }
    }

    public void setMeasureKotlinScripts(boolean measureKotlinScripts) {
        synchronized (LOCK) {
            this.measureKotlinScripts = measureKotlinScripts;
        }
    }

    /// The option as saved: a run measures the Gradle scripts only if [#isMeasureKotlinScripts] too.
    public boolean isMeasureGradleScripts() {
        synchronized (LOCK) {
            return measureGradleScripts;
        }
    }

    public void setMeasureGradleScripts(boolean measureGradleScripts) {
        synchronized (LOCK) {
            this.measureGradleScripts = measureGradleScripts;
        }
    }

    public boolean isMeasureOtherKotlinPlatforms() {
        synchronized (LOCK) {
            return measureOtherKotlinPlatforms;
        }
    }

    public void setMeasureOtherKotlinPlatforms(boolean measureOtherKotlinPlatforms) {
        synchronized (LOCK) {
            this.measureOtherKotlinPlatforms = measureOtherKotlinPlatforms;
        }
    }

    public boolean isMarkHotSpotsInProjectView() {
        return markHotSpotsInProjectView;
    }

    public void setMarkHotSpotsInProjectView(boolean markHotSpotsInProjectView) {
        synchronized (LOCK) {
            this.markHotSpotsInProjectView = markHotSpotsInProjectView;
        }
    }

    @NotNull
    public PluginLanguage getLanguage() {
        return language;
    }

    public void setLanguage(@NotNull PluginLanguage language) {
        synchronized (LOCK) {
            this.language = language;
        }
    }

    /// The choices of the last CSV export, which the next one offers again.
    @NotNull
    public CsvOptions lastCsvOptions() {
        synchronized (LOCK) {
            return new CsvOptions(csvSeparator != null ? csvSeparator : CsvOptions.DEFAULT.separator(), csvBom,
                    csvMetricIds);
        }
    }

    public void rememberCsvOptions(@NotNull CsvOptions options) {
        synchronized (LOCK) {
            csvSeparator = options.separator();
            csvBom = options.bom();
            csvMetricIds = options.metricIds();
        }
    }

    /// The format of the last export of results, which the next one starts with; the HTML report before the first one.
    @NotNull
    public ExportFormat lastExportFormat() {
        synchronized (LOCK) {
            return exportFormat != null ? exportFormat : ExportFormat.HTML;
        }
    }

    public void rememberExportFormat(@NotNull ExportFormat format) {
        synchronized (LOCK) {
            exportFormat = format;
        }
    }

    public boolean isCurrentFileInCodeOrder() {
        synchronized (LOCK) {
            return currentFileInCodeOrder;
        }
    }

    public void setCurrentFileInCodeOrder(boolean currentFileInCodeOrder) {
        synchronized (LOCK) {
            this.currentFileInCodeOrder = currentFileInCodeOrder;
        }
    }

    public boolean isCurrentFileEveryMetric() {
        synchronized (LOCK) {
            return currentFileEveryMetric;
        }
    }

    public void setCurrentFileEveryMetric(boolean currentFileEveryMetric) {
        synchronized (LOCK) {
            this.currentFileEveryMetric = currentFileEveryMetric;
        }
    }

    public boolean isOnlyNewCode() {
        synchronized (LOCK) {
            return onlyNewCode;
        }
    }

    public void setOnlyNewCode(boolean onlyNewCode) {
        synchronized (LOCK) {
            this.onlyNewCode = onlyNewCode;
        }
    }

    public boolean isCheckBeforeCommit() {
        synchronized (LOCK) {
            return checkBeforeCommit;
        }
    }

    public void setCheckBeforeCommit(boolean checkBeforeCommit) {
        synchronized (LOCK) {
            this.checkBeforeCommit = checkBeforeCommit;
        }
    }

    /// The layout of the profile. A layout saved under the old key, the bare name or id, is moved to the new key the
    /// first time it is read; a user profile with the name of a prebuilt one is told apart through the repository.
    public MetricDisplaySpecification getDisplaySpecification(MetricsProfile profile) {
        return getDisplaySpecification(profile,
                name -> MetricsProfileRepository.getInstance().getProfileByName(name) != null);
    }

    /// @param userProfileExists whether a user profile has this exact name
    MetricDisplaySpecification getDisplaySpecification(MetricsProfile profile, Predicate<String> userProfileExists) {
        final String key = layoutKey(profile);
        final String legacyKey = legacyLayoutKey(profile);
        // a legacy layout is the prebuilt profile's only if no user profile has that name; asked before the lock. The
        // project profiles came after the prefixes: no legacy layout is theirs
        final boolean legacyIsMine = !profile.isProjectProfile()
                && (!profile.isPrebuilt() || !userProfileExists.test(legacyKey));
        synchronized (LOCK) {
            if (legacyIsMine && !displaySpecifications.containsKey(key)) {
                final MetricDisplaySpecification legacy = displaySpecifications.remove(legacyKey);
                if (legacy != null) {
                    displaySpecifications.put(key, legacy);
                }
            }
            return displaySpecifications.computeIfAbsent(key, k -> new MetricDisplaySpecification());
        }
    }

    /// Gives a profile the layout that another one has now, as the one to start with; each then changes its own.
    public void copyDisplaySpecification(@NotNull MetricsProfile from, @NotNull MetricsProfile to) {
        final MetricDisplaySpecification layout = getDisplaySpecification(from);
        synchronized (LOCK) {
            displaySpecifications.put(layoutKey(to), layout.copy());
        }
    }

    public void removeDisplaySpecification(MetricsProfile profile) {
        synchronized (LOCK) {
            displaySpecifications.remove(layoutKey(profile));
        }
    }

    @Override
    public StauMetroConfig getState() {
        synchronized (LOCK) {
            final StauMetroConfig copy = new StauMetroConfig();
            copy.copyFrom(this);
            return copy;
        }
    }

    @Override
    public void loadState(@NotNull StauMetroConfig state) {
        synchronized (LOCK) {
            copyFrom(state);
        }
    }

    /// The settings were never saved in this IDE, where the plugin is new.
    @Override
    public void noStateLoaded() {
        final String version = PluginUpdate.versionOfNewSettings();
        updateLastVersion(last -> version);
    }

    // The caller holds the lock; the layouts are copied, so this state shares nothing with the other one
    private void copyFrom(StauMetroConfig state) {
        selectedProfile = state.selectedProfile;
        prebuilt = state.prebuilt;
        selectedInProject = state.selectedInProject;
        autoscroll = state.autoscroll;
        groupMetricsByAspect = state.groupMetricsByAspect;
        showOnlyWarnings = state.showOnlyWarnings;
        includeGeneratedCode = state.includeGeneratedCode;
        saveHistory = state.saveHistory;
        historyLimit = clampHistoryLimit(state.historyLimit);
        // a value this version does not know (a newer one, a hand-edited file) is deserialized as null
        language = state.language != null ? state.language : PluginLanguage.AUTO;
        // a separator this version does not know is deserialized as null too
        csvSeparator = state.csvSeparator != null ? state.csvSeparator : CsvOptions.DEFAULT.separator();
        csvBom = state.csvBom;
        csvMetricIds = state.csvMetricIds;
        measureKotlinScripts = state.measureKotlinScripts;
        measureGradleScripts = state.measureGradleScripts;
        measureOtherKotlinPlatforms = state.measureOtherKotlinPlatforms;
        markHotSpotsInProjectView = state.markHotSpotsInProjectView;
        countCommits = state.countCommits;
        commitMonths = clampCommitMonths(state.commitMonths);
        summarySort = state.summarySort != null ? state.summarySort : "";
        // a format this version does not know is deserialized as null too
        exportFormat = state.exportFormat != null ? state.exportFormat : ExportFormat.HTML;
        currentFileInCodeOrder = state.currentFileInCodeOrder;
        currentFileEveryMetric = state.currentFileEveryMetric;
        groupByPackage = state.groupByPackage;
        lastVersion = state.lastVersion != null ? state.lastVersion : "";
        onlyNewCode = state.onlyNewCode;
        checkBeforeCommit = state.checkBeforeCommit;
        if (state != this) {
            displaySpecifications.clear();
            state.displaySpecifications.forEach((name, layout) -> displaySpecifications.put(name, layout.copy()));
        }
    }

    // A prebuilt profile is found by its id, not by its name, which follows the language of the plugin. The prefix
    // keeps a user profile named like a prebuilt id apart from it, and an IDE profile apart from a project profile of
    // the same name
    private static String layoutKey(MetricsProfile profile) {
        final String prefix = switch (profile.getOrigin()) {
            case PREBUILT -> BUILTIN_PREFIX;
            case IDE -> USER_PREFIX;
            case PROJECT -> PROJECT_PREFIX;
        };
        return prefix + legacyLayoutKey(profile);
    }

    // The key of the versions before the prefixes
    private static String legacyLayoutKey(MetricsProfile profile) {
        final String prebuiltId = profile.getPrebuiltId();
        return prebuiltId != null ? prebuiltId : profile.getName();
    }
}
