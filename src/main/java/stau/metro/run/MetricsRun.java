package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.fileTypes.FileType;
import com.intellij.openapi.module.Module;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiPackage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.core.ResultSink;
import stau.metro.metrics.dependency.DependencyCouplings;
import stau.metro.metrics.dependency.DependencyCycles;
import stau.metro.metrics.psi.ElementLocation;
import stau.metro.metrics.psi.MethodSignatures;
import stau.metro.profile.MetricsProfile;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeKey;
import stau.metro.scope.ScopeName;
import stau.metro.settings.ExcludedCode;
import stau.metro.settings.RunSettings;

import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/// The outcome of a metrics run, or a snapshot read from a file: the values of every [MetricLevel], one
/// [MetricsResult] per level, plus where and when they were measured. It is also the [ResultSink] the computations of
/// the run report to.
///
/// **Filling and reading.** While the run goes on, [MetricsRunner] writes it in the thread of the run, inside the
/// read actions of the run; the view reads it after the run ends. It is not synchronized, so nobody may read it
/// while the run is in progress. A snapshot read from a file ([SnapshotFile]) has no run behind it: its
/// [#getCalculatedMetrics] is `null`, it has no scope ([#setScope]) and its origin is the one the file names.
///
/// **Origin.** The project and the scope of a run come from its [AnalysisScope] once [#setOrigin] is called (done by
/// the caller after the run, not by the runner); those of a snapshot come from its file, or are unknown (`null`) for
/// an old one. The scope has a name, to show, and a key, to compare: see [#getScopeKey].
public class MetricsRun implements ResultSink {

    // The levels whose rows may have a qualified key ([RowKeys]): those of the elements declared in a file
    private static final List<MetricLevel> LEVELS_IN_FILES =
            List.of(MetricLevel.CLASS, MetricLevel.INTERFACE, MetricLevel.METHOD);

    private final Map<MetricLevel, MetricsResult> metricResults = new EnumMap<>(MetricLevel.class);
    private String profileName = null;
    private AnalysisScope scope = null;
    private TimeStamp timestamp = null;
    // the version of the plugin that measured a run read from a file, as the file says; null for a run measured here
    private @Nullable String pluginVersion = null;
    // the origin read from a snapshot; a run with a scope takes it from the scope
    private @Nullable String projectName = null;
    private @Nullable String scopeName = null;
    private @Nullable String scopeKey = null;
    private @Nullable String profileKey = null;
    // the metrics whose calculation began, with or without values; null when unknown (snapshot, hand-built run)
    private @Nullable Set<Metric> calculatedMetrics = null;
    // the source files the traversal measured; -1 when unknown (snapshot, hand-built run)
    private int sourceFiles = -1;
    // whether the project had files of a language the run could not measure (Kotlin without its plugin); null when not
    // looked for (a run of part of the project, a snapshot, a hand-built run)
    private @Nullable Boolean unmeasuredLanguage = null;
    // when the run began, by System.nanoTime(); null when unknown (snapshot, hand-built run)
    private @Nullable Long startedAt = null;
    // whether the project had unloaded modules when the run ended
    private boolean unloadedModules = false;
    // where the measurement settings of the run came from; null when unknown (snapshot, hand-built run)
    private @Nullable SettingsSource settingsSource = null;
    // the code that the project left out of the run, and how many source files of its scope that was
    private @NotNull ExcludedCode excludedCode = ExcludedCode.NONE;
    private int excludedFiles = 0;
    private @Nullable Set<RunSettings.Option> options = null;
    // the metrics that failed on some file, whose values may be partial
    private Set<Metric> partialMetrics = Set.of();
    // the metrics that failed in a step of the whole run (prepare, begin or end), which have no values
    private Set<Metric> failedMetrics = Set.of();
    // the groups that the metric Cyclic Dependencies counts; null when unknown (snapshot, hand-built run)
    private @Nullable DependencyCycles dependencyCycles = null;
    private @Nullable DependencyCouplings dependencyCouplings = null;
    // the signatures of the methods of the file in progress, computed once for all their metrics; only that file is kept
    private @Nullable PsiFile signatureFile = null;
    private final Map<PsiMethod, String> signatures = new HashMap<>();
    // the origin and the place of the elements of the last file recorded, computed once for all of them
    private @Nullable PsiFile originFile = null;
    private @Nullable RowOrigin fileOrigin = null;
    private @Nullable ElementPlace filePlace = null;

    public MetricsRun() {
        final MetricLevel[] levels = MetricLevel.values();
        for (MetricLevel level : levels) {
            metricResults.put(level, new MetricsResult());
        }
    }

    /// The metrics that have at least one value in any level, in no particular order. See [#getCalculatedMetrics] for
    /// the ones that were calculated, with values or without. The list is unmodifiable.
    public List<Metric> getMetrics() {
        return metricResults.values().stream().flatMap(result -> Arrays.stream(result.getMetrics())).distinct()
                .toList();
    }

    /// Files the value in the level of the metric under the key of the element: the qualified name of a package or
    /// class, the signature of a method ([MethodSignatures]), the name of a module or of a file type, `"project"`.
    /// Recording the same key again for the metric replaces the value. A class or interface without a qualified
    /// name is ignored, as [ResultSink] says. The element is kept (as a smart pointer for PSI) so that the view can
    /// navigate to it.
    ///
    /// A class, interface or method whose key another one of a different file already has (the same class in two
    /// modules) gets a row of its own: the keys of both are qualified with where each is declared, as
    /// [MetricsResult#keyFor] says; the rows without a clash keep their plain key.
    ///
    /// A PSI element is read, so the call comes from inside a read action, as the computations do; the signature of
    /// a method, and the origin of the elements of a file, are computed once for all the metrics of its file
    /// ([#forgetCurrentFile] drops them).
    ///
    /// @throws IllegalArgumentException if the element is not of the type of the level of the metric
    @Override
    public void record(@NotNull Metric metric, @NotNull Object element, double value) {
        record(metric, element, value, 1.0);
    }

    @Override
    public void record(@NotNull Metric metric, @NotNull Object element, double numerator, double denominator) {
        final MetricLevel level = metric.getLevel();
        if (!level.elementType().isInstance(element)) {
            throw new IllegalArgumentException(metric.getId() + " is a " + level + " metric: expected a "
                    + level.elementType().getSimpleName() + ", got " + element.getClass().getName());
        }
        final MetricsResult results = getResults(level);
        final String key = switch (level) {
            case PROJECT -> "project";
            case MODULE -> ((Module) element).getName();
            case PACKAGE -> ((PsiPackage) element).getQualifiedName();
            // The name does not depend on the IDE language, unlike the description shown in the table
            case FILE_TYPE -> ((FileType) element).getName();
            // Null for a class without a qualified name (an anonymous one): nothing is recorded
            case CLASS, INTERFACE -> FileRowKeys.of((PsiClass) element);
            case METHOD -> methodKey((PsiMethod) element);
        };
        if (key == null) {
            return;
        }
        if (level == MetricLevel.PACKAGE) {
            // one row for the package, whichever modules it spans
            results.postValue(metric, key, numerator, denominator);
            results.setElementForMeasuredObject(key, (PsiElement) element);
        } else if (element instanceof PsiElement psi) {
            post(results, metric, key, psi, numerator, denominator);
        } else {
            results.postValue(metric, key, numerator, denominator);
            if (element instanceof Module || element instanceof FileType) {
                results.setOriginalForMeasuredObject(key, element);
            }
        }
    }

    /// Files the value under the key the caller gives and keeps the element (as a smart pointer) for navigation, as
    /// [#record(Metric, Object, double, double)] does once it has the key, qualifying it as that method does if an
    /// element of another file has it too.
    ///
    /// @throws IllegalArgumentException if the metric is not a method, class or interface metric
    @Override
    public void record(@NotNull Metric metric, @NotNull String key, @NotNull PsiElement element,
                       double numerator, double denominator) {
        final MetricLevel level = metric.getLevel();
        if (level != MetricLevel.METHOD && level != MetricLevel.CLASS && level != MetricLevel.INTERFACE) {
            throw new IllegalArgumentException(metric.getId() + " is a " + level
                    + " metric: only method, class and interface values are recorded under a given key");
        }
        post(getResults(level), metric, key, element, numerator, denominator);
    }

    // Files the value of a class, interface or method under its key, qualified if another element has it too
    private void post(MetricsResult results, Metric metric, String key, PsiElement element,
                      double numerator, double denominator) {
        final String rowKey = results.keyFor(key, originOf(element));
        results.postValue(metric, rowKey, numerator, denominator);
        results.setElementForMeasuredObject(rowKey, element);
        results.setPlaceForMeasuredObject(rowKey, placeOf(element));
    }

    private @Nullable RowOrigin originOf(@NotNull PsiElement element) {
        readFileOf(element);
        return fileOrigin;
    }

    private @NotNull ElementPlace placeOf(@NotNull PsiElement element) {
        readFileOf(element);
        return Objects.requireNonNull(filePlace);
    }

    // The elements of a file have one origin and one place; one without a file has its own
    private void readFileOf(@NotNull PsiElement element) {
        final PsiFile file = element.getContainingFile();
        if (file == null || file != originFile) {
            originFile = file;
            fileOrigin = RowOrigin.of(element);
            filePlace = new ElementPlace(fileOrigin == null ? null : fileOrigin.module(),
                    ElementLocation.packageNameOf(element));
        }
    }

    String methodKey(@NotNull PsiMethod method) {
        final PsiFile file = method.getContainingFile();
        if (file != signatureFile) {
            forgetCurrentFile();
            signatureFile = file;
        }
        return signatures.computeIfAbsent(method, FileRowKeys::of);
    }

    // Drops the signatures and the origin kept for the file in progress, so that no PSI of it stays reachable from
    // the run.
    void forgetCurrentFile() {
        signatureFile = null;
        signatures.clear();
        originFile = null;
        fileOrigin = null;
        filePlace = null;
    }

    /// The values of one level; empty, never `null`, if the run has none.
    public MetricsResult getResults(@NotNull MetricLevel level) {
        return metricResults.get(level);
    }

    private void setResults(@NotNull MetricLevel level, @NotNull MetricsResult results) {
        metricResults.put(level, results);
    }

    /// The metrics whose calculation began in this run, with or without values: the Summary uses it to tell a metric
    /// that was not calculated from one that measured nothing. `null` if it is not known (a snapshot, a run built by
    /// hand). Kept in memory only: a snapshot file does not store it.
    ///
    /// @return an unmodifiable set, or `null`
    public @Nullable Set<Metric> getCalculatedMetrics() {
        return calculatedMetrics;
    }

    public void setCalculatedMetrics(@NotNull Collection<Metric> metrics) {
        calculatedMetrics = Set.copyOf(metrics);
    }

    /// How many source files (Java or Kotlin, those a language of the plugin measures) the traversal of the run
    /// measured; -1 if it is not known (a snapshot, a run built by hand). Kept in memory only: a snapshot file does not
    /// store it.
    public int getSourceFiles() {
        return sourceFiles;
    }

    public void setSourceFiles(int count) {
        sourceFiles = count;
    }

    /// Whether the project had files of a language that the plugin measures through an optional language support, but
    /// that no support of this run could measure: Kotlin files with the Kotlin plugin disabled, say. Their elements are
    /// not in the run though they exist. A run of the whole project looks for them in it, and one of changed files
    /// among those files; `true` when it is not known (a run of another part of the project, a snapshot, a run built by
    /// hand), so that the run is never taken to have measured every element. Kept in memory only: a snapshot file does
    /// not store it.
    public boolean hasUnmeasuredLanguage() {
        return !Boolean.FALSE.equals(unmeasuredLanguage);
    }

    public void setUnmeasuredLanguage(boolean unmeasuredLanguage) {
        this.unmeasuredLanguage = unmeasuredLanguage;
    }

    /// When the run began, by [System#nanoTime]: an acceptance added or changed after then may be of an element the run
    /// did not see, as one created since, and is never taken as missing. `null` when it is not known (a snapshot, a
    /// run built by hand). Kept in memory only, and comparable only within the process that measured.
    public @Nullable Long getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(@Nullable Long startedAt) {
        this.startedAt = startedAt;
    }

    /// Whether the project had unloaded modules when the run ended: no run measures their elements. `false` when it is
    /// not known (a snapshot, a run built by hand). Kept in memory only: a snapshot file does not store it.
    public boolean hasUnloadedModules() {
        return unloadedModules;
    }

    public void setUnloadedModules(boolean unloadedModules) {
        this.unloadedModules = unloadedModules;
    }

    /// Where the measurement settings of the run (generated code, scripts...) came from, when it began; `null` when it
    /// is not known (a snapshot, a run built by hand). Kept in memory only: a snapshot file does not store it.
    public @Nullable SettingsSource getSettingsSource() {
        return settingsSource;
    }

    public void setSettingsSource(@Nullable SettingsSource settingsSource) {
        this.settingsSource = settingsSource;
    }

    /// The code that the project did not measure when the run began. A snapshot has that of the run it was taken from;
    /// one without it was taken from a run that left none out, as those of the versions before the list.
    public @NotNull ExcludedCode getExcludedCode() {
        return excludedCode;
    }

    /// How many source files of the scope of the run were not measured only because of [#getExcludedCode]
    /// ([TraversedFiles#countExcluded]).
    public int getExcludedFiles() {
        return excludedFiles;
    }

    public void setExcluded(@NotNull ExcludedCode code, int files) {
        excludedCode = code;
        excludedFiles = files;
    }

    /// Whether the project left other code out of the other run, so that an element may be only in one of them, and a
    /// package, a module or the project may have other values, though the code has not changed.
    ///
    /// Two lists that are not the same are not always other code: they left nothing out of either run, or one has the
    /// entries of the other and left out as many files, so that its own entries cover nothing more in the scope.
    public boolean hasOtherExcludedCodeThan(@NotNull MetricsRun other) {
        if (excludedCode.equals(other.excludedCode)) {
            return false;
        }
        return excludedFiles != other.excludedFiles || excludedFiles > 0
                && !excludedCode.includes(other.excludedCode) && !other.excludedCode.includes(excludedCode);
    }

    /// The measurement options that were on when the run began ([RunSettings#measured]); `null` when they are not known,
    /// as in the snapshots of the versions that did not write them.
    public @Nullable Set<RunSettings.Option> getOptions() {
        return options;
    }

    public void setOptions(@Nullable Set<RunSettings.Option> options) {
        this.options = options == null ? null : Set.copyOf(options);
    }

    /// The measurement options that were on in only one of the two runs, so that the values can differ though the code
    /// has not changed; none if those of either are not known.
    public @NotNull Set<RunSettings.Option> optionsOnlyInOneOf(@NotNull MetricsRun other) {
        final Set<RunSettings.Option> different = EnumSet.noneOf(RunSettings.Option.class);
        if (options != null && other.options != null) {
            for (RunSettings.Option option : RunSettings.Option.values()) {
                if (options.contains(option) != other.options.contains(option)) {
                    different.add(option);
                }
            }
        }
        return different;
    }

    /// The dependency cycles that the run found, whose sizes are the values of the metric Cyclic Dependencies; `null` when
    /// they are not known: no metric of the run counts them, a snapshot, a run built by hand. Kept in memory only: a
    /// snapshot file does not store them.
    public @Nullable DependencyCycles getDependencyCycles() {
        return dependencyCycles;
    }

    public void setDependencyCycles(@Nullable DependencyCycles dependencyCycles) {
        this.dependencyCycles = dependencyCycles;
    }

    /// What each class of the run is coupled to, whose sizes are the values of the metric Coupling Between Objects; `null`
    /// when it is not known, as [#getDependencyCycles].
    public @Nullable DependencyCouplings getDependencyCouplings() {
        return dependencyCouplings;
    }

    public void setDependencyCouplings(@Nullable DependencyCouplings dependencyCouplings) {
        this.dependencyCouplings = dependencyCouplings;
    }

    /// Where the measurement settings of a run came from ([stau.metro.settings.RunSettings#effective]).
    public enum SettingsSource {
        /// The project shares them in `.idea/stau-metro-run.xml`, and this version read the file exactly.
        SHARED,
        /// The project shares them in a file this version did not read exactly (a newer format, an unknown option):
        /// the run may not measure what the file says.
        SHARED_INEXACT,
        /// The project shares none: those of this IDE.
        IDE
    }

    /// The metrics that failed on some file of this run: their values were posted without that file. A metric that
    /// failed as well in a step of the whole run is failed ([#getFailedMetrics]), not partial. Empty (never `null`)
    /// if none did; a snapshot has those of the run it was taken from, or none if its file is older than this record.
    ///
    /// @return an unmodifiable set
    public @NotNull Set<Metric> getPartialMetrics() {
        return partialMetrics;
    }

    public void setPartialMetrics(@NotNull Collection<Metric> metrics) {
        partialMetrics = Set.copyOf(metrics);
    }

    /// The metrics that failed in a step of the whole run (preparing its inputs, beginning or ending): they have no
    /// values, since those of a metric that failed while it posted them ([MetricPass#end]) are dropped
    /// ([#discardValues]) rather than shown as complete. Empty (never `null`) if none did; a snapshot has those of
    /// the run it was taken from, or none if its file is older than this record.
    ///
    /// @return an unmodifiable set
    public @NotNull Set<Metric> getFailedMetrics() {
        return failedMetrics;
    }

    public void setFailedMetrics(@NotNull Collection<Metric> metrics) {
        failedMetrics = Set.copyOf(metrics);
    }

    /// Drops every value of the metric, and the rows left without values. The keys of the elements with the same name
    /// stay qualified for the values recorded later ([MetricsResult#withMetrics]).
    public void discardValues(@NotNull Metric metric) {
        final MetricLevel level = metric.getLevel();
        setResults(level, getResults(level).withMetrics(other -> !other.equals(metric)));
    }

    public String getProfileName() {
        return profileName;
    }

    public void setProfileName(String profileName) {
        this.profileName = profileName;
    }

    public TimeStamp getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(TimeStamp timestamp) {
        this.timestamp = timestamp;
    }

    /// The version of the plugin that measured the run: for one read from a snapshot or from the history, the one its
    /// file says, which a file written again from it keeps; for any other, the one that is running.
    public @NotNull String getPluginVersion() {
        return pluginVersion != null ? pluginVersion : PluginVersion.get();
    }

    /// @param pluginVersion the version that the file of the run says; `null` if it says none
    public void setPluginVersion(@Nullable String pluginVersion) {
        this.pluginVersion = pluginVersion;
    }

    /// Whether another version of the plugin measured the other run, so that the same code may have other values in it.
    public boolean hasOtherVersionThan(@NotNull MetricsRun other) {
        return !getPluginVersion().equals(other.getPluginVersion());
    }

    public void setScope(AnalysisScope scope) {
        this.scope = scope;
    }

    /// Sets the profile name, the scope and the time stamp (now) of a run that has just finished.
    public void setOrigin(String profileName, AnalysisScope scope) {
        setProfileName(profileName);
        setScope(scope);
        setTimestamp(new TimeStamp());
    }

    /// Sets the profile, by its name and its key ([#profileKeyOf]), the scope and the time stamp (now) of a run that
    /// has just finished.
    public void setOrigin(@NotNull MetricsProfile profile, AnalysisScope scope) {
        setOrigin(profile.getName(), scope);
        setProfileKey(profileKeyOf(profile));
    }

    /// The stable identity of a profile, the same in any language of the plugin: `builtin:` and the id of a prebuilt
    /// profile, whose name is translated, or `user:` and the name of a user profile. Written in snapshot files, so
    /// it is a format.
    @SuppressWarnings("HardCodedStringLiteral")
    public static @NotNull String profileKeyOf(@NotNull MetricsProfile profile) {
        final String prebuiltId = profile.getPrebuiltId();
        return profile.isPrebuilt() && prebuiltId != null ? "builtin:" + prebuiltId : "user:" + profile.getName();
    }

    /// The stable identity of the profile of the run ([#profileKeyOf]); `null` when not known (a snapshot of before
    /// the key, a run built by hand), when the profile is told by its name.
    public @Nullable String getProfileKey() {
        return profileKey;
    }

    public void setProfileKey(@Nullable String profileKey) {
        this.profileKey = profileKey;
    }

    /// The name of the project the run measured: that of its scope, or the one the snapshot names. `null` when not
    /// known (an old snapshot, a run built by hand).
    public @Nullable String getProjectName() {
        return scope != null ? scope.getProject().getName() : projectName;
    }

    public void setProjectName(@Nullable String projectName) {
        this.projectName = projectName;
    }

    /// The display name of the scope the run measured: that of its scope (asked in a read action), or the one the
    /// snapshot names. `null` when not known. The platform translates it, so it is for showing: see [#getScopeKey] to
    /// tell scopes apart.
    public @Nullable String getScopeName() {
        return scope != null ? ScopeName.of(scope) : scopeName;
    }

    public void setScopeName(@Nullable String scopeName) {
        this.scopeName = scopeName;
    }

    /// The stable identity of the scope the run measured, the same in any language of the IDE (see [ScopeKey]): that
    /// of its scope (asked in a read action), or the one the snapshot names. `null` when not known: a snapshot of
    /// before the key, or a scope of a kind that has none.
    public @Nullable String getScopeKey() {
        return scope != null ? ScopeKey.of(scope) : scopeKey;
    }

    public void setScopeKey(@Nullable String scopeKey) {
        this.scopeKey = scopeKey;
    }

    /// Whether the run measured only some of the files of its scope, those changed since a reference
    /// ([ChangedFilesScope]): the elements of the other files are not in it though they are not gone, and the values of
    /// its packages, modules, file types and project cover only those files. Known from the scope; for a snapshot or
    /// a run read from the history, from its key, which says so only if the scope within which the files were
    /// changed had a key too ([ScopeKey]). `false` when it is not known: a snapshot of before the key, or a scope
    /// without one.
    public boolean isPartial() {
        return scope != null ? scope instanceof ChangedFilesScope : ScopeKey.isChangedFiles(scopeKey);
    }

    /// The reference since which a run of the files changed since one ([#isPartial]) measured them: known from the
    /// scope, or for a snapshot or a run read from the history from its key ([ScopeKey#referenceOf]). `null` for a
    /// run of another scope, and when it is not known.
    public @Nullable String getChangedSince() {
        if (scope != null) {
            return scope instanceof ChangedFilesScope changed ? changed.getReference() : null;
        }
        return ScopeKey.referenceOf(scopeKey);
    }

    /// The origin that a comparison of this run looks for, besides its own ([#sameOriginAs]): for a run of the files
    /// changed since a reference ([#isPartial]), a run without values of the scope they changed within, the whole
    /// project when none, which a whole run of that scope measured; known from the scope, or for a snapshot or a run
    /// read from the history from its key ([ScopeKey#withinOf]). This run when it has no such scope.
    public @NotNull MetricsRun withinOrigin() {
        if (scope instanceof ChangedFilesScope changed) {
            final AnalysisScope within = changed.getWithin();
            final MetricsRun origin = emptyCopy();
            origin.scope = within != null ? within : new AnalysisScope(changed.getProject());
            return origin;
        }
        final String within = scope == null ? ScopeKey.withinOf(scopeKey) : null;
        if (within == null) {
            return this;
        }
        final MetricsRun origin = emptyCopy();
        origin.scopeKey = within;
        return origin;
    }

    /// Whether this run and the other can be compared without surprises.
    ///
    /// The scopes are told apart by their key when both runs have one, and by their display name when either does
    /// not (a snapshot of before the key), which is as reliable as the name: in another language of the IDE it
    /// differs.
    ///
    /// @return `false` when both runs know their project or their scope and it differs; a comparison between them
    ///         then shows the elements outside either one as new or removed
    public boolean sameOriginAs(@NotNull MetricsRun other) {
        return compatible(getProjectName(), other.getProjectName()) && sameScopeAs(other);
    }

    /// Whether a comparison of this run with the other needs no warning that they measured another project or scope:
    /// they have the same origin ([#sameOriginAs]), or the scope within which the files of either changed
    /// ([#withinOrigin]) is the scope of the other, or the one within which its own files changed. A run of the files
    /// changed since a reference is so compared with a whole run of the scope they changed within, either way, and
    /// with a run of the files changed within it since another reference, which says instead that it is partial.
    public boolean hasComparableOrigin(@NotNull MetricsRun other) {
        return sameOriginAs(other) || withinOrigin().sameOriginAs(other.withinOrigin());
    }

    private boolean sameScopeAs(MetricsRun other) {
        final String key = getScopeKey();
        final String otherKey = other.getScopeKey();
        return key != null && otherKey != null ? key.equals(otherKey)
                : compatible(getScopeName(), other.getScopeName());
    }

    /// Whether this run and the other measured the same scope with the same profile, so that they are runs of one
    /// series in the history of a project: by their keys when both runs have them, by their names when either does
    /// not. Unlike [#sameOriginAs], an unknown name matches only an unknown name.
    public boolean sameSeriesAs(@NotNull MetricsRun other) {
        return same(getProfileKey(), other.getProfileKey(), getProfileName(), other.getProfileName())
                && same(getScopeKey(), other.getScopeKey(), getScopeName(), other.getScopeName());
    }

    private static boolean same(@Nullable String key, @Nullable String otherKey, @Nullable String name,
                                @Nullable String otherName) {
        return key != null && otherKey != null ? key.equals(otherKey) : Objects.equals(name, otherName);
    }

    private static boolean compatible(@Nullable String a, @Nullable String b) {
        return a == null || b == null || a.equals(b);
    }

    public MetricsRun filterRowsWithoutWarnings(@NotNull MetricsProfile profile) {
        return filterRowsWithoutWarnings(profile, null);
    }

    /// A copy with only the rows that have a warning in this run or in `other`, the run it is compared with (see
    /// [MetricsResult#filterRowsWithoutWarnings(MetricsProfile, MetricsResult)]); it keeps the origin, the profile
    /// name, the time stamp and the calculated, partial and failed metrics. Every metric of the run must be in the
    /// profile.
    ///
    /// @param other the run it is compared with, or `null` if there is none
    public MetricsRun filterRowsWithoutWarnings(@NotNull MetricsProfile profile, @Nullable MetricsRun other) {
        return filterRowsWithoutWarnings(profile, other, Acceptances.NONE);
    }

    /// The copy of [#filterRowsWithoutWarnings(MetricsProfile, MetricsRun)] without the warnings an acceptance covers
    /// ([Acceptances#covers]), in this run or in `other`: a row whose every warning is accepted is left out.
    public MetricsRun filterRowsWithoutWarnings(@NotNull MetricsProfile profile, @Nullable MetricsRun other,
                                                @NotNull Acceptances acceptances) {
        final MetricsRun out = emptyCopy();
        out.calculatedMetrics = calculatedMetrics;
        out.partialMetrics = partialMetrics;
        out.failedMetrics = failedMetrics;

        final Set<MetricLevel> levels = metricResults.keySet();
        for (MetricLevel level : levels) {
            final MetricsResult results = getResults(level);
            final MetricsResult filteredResults = results.filterRowsWithoutWarnings(profile,
                    other == null ? null : other.getResults(level), acceptances);
            out.setResults(level, filteredResults);
        }

        return out;
    }

    /// Gives the classes, interfaces and methods of a run of part of the project the keys they have in a snapshot and in
    /// the acceptances of the project, which are matched by key. A run qualifies the key of an element only when it
    /// measures another one of the same name ([RowKeys]), so a class of two modules is `com.acme.Util [app]` in a run
    /// of the project and `com.acme.Util` in one of the files changed in `app`. The snapshot goes first when they
    /// differ. A run of the whole project has the keys that count, and keeps them.
    ///
    /// The keys of a run do not change afterwards. What it is judged or compared with later is read with them: the
    /// acceptances with [Acceptances#withKeysOf], and in the IDE, where the snapshot comes once the run is shown, that
    /// one with [#withKeysOf].
    ///
    /// To be called once the run has ended and has its origin ([#setOrigin]), before anyone reads it.
    public void alignKeys(@Nullable MetricsRun snapshot, @NotNull Acceptances acceptances) {
        if (hasKeysOfProject()) {
            return;
        }
        for (MetricLevel level : LEVELS_IN_FILES) {
            final MetricsResult results = getResults(level);
            final List<Set<String>> references = new ArrayList<>(2);
            if (snapshot != null) {
                references.add(Set.of(snapshot.getResults(level).getMeasuredObjects()));
            }
            final Set<String> metricIds = Arrays.stream(results.getMetrics()).map(Metric::getId)
                    .collect(Collectors.toSet());
            references.add(acceptances.all().stream().filter(acceptance -> metricIds.contains(acceptance.metricId()))
                    .map(Acceptance::element).collect(Collectors.toSet()));
            results.alignKeys(references);
        }
    }

    /// Whether the classes, interfaces and methods of the run have the keys of a run of the whole project, being one.
    /// The run of a part of it, or of a scope that is not known, may not qualify the key of an element that shares its
    /// name with one it did not measure ([#alignKeys]).
    public boolean hasKeysOfProject() {
        return ScopeKey.isWholeProject(getScopeKey());
    }

    /// The keys that the element of a row can have in the acceptances of the project and in other runs, its own first:
    /// that one alone in a run of the whole project, whose keys count ([#hasKeysOfProject]), and those of
    /// [MetricsResult#possibleKeys] otherwise.
    public @NotNull List<String> possibleKeys(@NotNull MetricLevel level, @NotNull String key) {
        return level.isAggregate() || hasKeysOfProject() ? List.of(key) : getResults(level).possibleKeys(key);
    }

    /// This run, a snapshot to compare `run` with, with the keys that `run` gives the elements of both, so that an
    /// element is not a new one there and a removed one here only because one of the two measured another of its name.
    /// The rows are renamed in the copy, never in `run`, whose keys are those of whoever shows it:
    ///
    /// - when `run` is of part of the project, the rows of its elements get the keys they have in it
    ///   ([MetricsResult#withKeysOf]);
    /// - when this one is, the rows with a name that `run` has several elements of are left out, as this one does not
    ///   tell which of them it measured ([MetricsResult#withoutNamesSharedIn]).
    ///
    /// Two runs of the whole project have the keys that count, and stay as they are.
    ///
    /// @return a copy, or this same run when nothing changes
    public @NotNull MetricsRun withKeysOf(@NotNull MetricsRun run) {
        final boolean runOfPart = !run.hasKeysOfProject();
        final boolean ofPart = isPartial() || getScopeKey() != null && !hasKeysOfProject();
        final Map<MetricLevel, MetricsResult> changed = new EnumMap<>(MetricLevel.class);
        for (MetricLevel level : LEVELS_IN_FILES) {
            final MetricsResult others = run.getResults(level);
            final MetricsResult renamed = runOfPart ? getResults(level).withKeysOf(others) : getResults(level);
            final MetricsResult comparable = ofPart ? renamed.withoutNamesSharedIn(others) : renamed;
            if (comparable != getResults(level)) {
                changed.put(level, comparable);
            }
        }
        if (changed.isEmpty()) {
            return this;
        }
        final MetricsRun out = emptyCopy();
        out.calculatedMetrics = calculatedMetrics;
        out.partialMetrics = partialMetrics;
        out.failedMetrics = failedMetrics;
        for (MetricLevel level : metricResults.keySet()) {
            out.setResults(level, changed.getOrDefault(level, getResults(level)));
        }
        return out;
    }

    /// A copy with only the rows of the given elements of each level, keeping what [#filterRowsWithoutWarnings] keeps:
    /// the origin, the profile name, the time stamp and the calculated, partial and failed metrics. A level that has
    /// no entry has no rows.
    public @NotNull MetricsRun withRows(@NotNull Map<MetricLevel, ? extends Collection<String>> elements) {
        final MetricsRun out = emptyCopy();
        out.calculatedMetrics = calculatedMetrics;
        out.partialMetrics = partialMetrics;
        out.failedMetrics = failedMetrics;
        for (MetricLevel level : metricResults.keySet()) {
            final Collection<String> wanted = elements.get(level);
            out.setResults(level, getResults(level).withRows(wanted == null ? List.of() : wanted));
        }
        return out;
    }

    /// A copy with only the metrics that satisfy `keep` and the elements they measure: an element measured only by
    /// metrics left out is dropped. It keeps the origin, the profile name and the time stamp; the calculated, the
    /// partial and the failed metrics are filtered with `keep` too.
    public @NotNull MetricsRun withMetrics(@NotNull Predicate<Metric> keep) {
        final MetricsRun out = emptyCopy();
        out.calculatedMetrics = calculatedMetrics == null ? null
                : calculatedMetrics.stream().filter(keep).collect(Collectors.toUnmodifiableSet());
        out.partialMetrics = partialMetrics.stream().filter(keep).collect(Collectors.toUnmodifiableSet());
        out.failedMetrics = failedMetrics.stream().filter(keep).collect(Collectors.toUnmodifiableSet());
        for (Map.Entry<MetricLevel, MetricsResult> entry : metricResults.entrySet()) {
            out.setResults(entry.getKey(), entry.getValue().withMetrics(keep));
        }
        return out;
    }

    /// A copy with the same results that names another profile as its own: one with the same metrics, as a copy of the
    /// profile this run was made with. This run, which others may be reading, is left as it is.
    public @NotNull MetricsRun withProfile(@NotNull MetricsProfile profile) {
        final MetricsRun out = emptyCopy();
        out.profileName = profile.getName();
        out.profileKey = profileKeyOf(profile);
        out.calculatedMetrics = calculatedMetrics;
        out.partialMetrics = partialMetrics;
        out.failedMetrics = failedMetrics;
        metricResults.forEach(out::setResults);
        return out;
    }

    // A run without values, with the origin, the profile name and the time stamp of this one
    private MetricsRun emptyCopy() {
        final MetricsRun out = new MetricsRun();
        out.scope = scope;
        out.projectName = projectName;
        out.scopeName = scopeName;
        out.scopeKey = scopeKey;
        out.profileKey = profileKey;
        out.profileName = profileName;
        out.timestamp = timestamp;
        out.pluginVersion = pluginVersion;
        out.sourceFiles = sourceFiles;
        out.unmeasuredLanguage = unmeasuredLanguage;
        out.startedAt = startedAt;
        out.unloadedModules = unloadedModules;
        out.settingsSource = settingsSource;
        out.excludedCode = excludedCode;
        out.excludedFiles = excludedFiles;
        out.options = options;
        out.dependencyCycles = dependencyCycles;
        out.dependencyCouplings = dependencyCouplings;
        return out;
    }

    /// Whether some value of an enabled metric of the profile is beyond a threshold.
    public boolean hasWarnings(@NotNull MetricsProfile profile) {
        return metricResults.values().stream().anyMatch(result -> result.hasWarnings(profile));
    }

    /// Whether the run has values to show. A run that measured no source file has only those of file types, if any:
    /// the accumulators of packages, modules and the project publish their rows whatever they measured, with 0 for no
    /// file, and those are not results.
    public boolean hasResults() {
        if (sourceFiles == 0) {
            return metricResults.get(MetricLevel.FILE_TYPE).hasValues();
        }
        return metricResults.values().stream().anyMatch(MetricsResult::hasValues);
    }
}
