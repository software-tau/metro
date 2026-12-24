package stau.metro.cli;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.diagnostic.ControlFlowException;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtilCore;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.Metric;
import stau.metro.core.MetricLevel;
import stau.metro.export.FileLinks;
import stau.metro.export.PsiSourceLocator;
import stau.metro.export.SourceLocator;
import stau.metro.hotspots.HotSpotFinder;
import stau.metro.hotspots.HotSpotReport;
import stau.metro.hotspots.HotSpotTexts;
import stau.metro.i18n.LevelNames;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProfileProblem;
import stau.metro.profile.ProjectProfiles;
import stau.metro.run.ElementNames;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunner;
import stau.metro.run.PluginVersion;
import stau.metro.run.ProjectRowKeys;
import stau.metro.run.SnapshotFile;
import stau.metro.run.SnapshotReading;
import stau.metro.run.TraversedFiles;
import stau.metro.scope.ChangedFilesException;
import stau.metro.scope.ChangedFilesScope;
import stau.metro.scope.ScopeName;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.RunSettings;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/// The headless command as a whole, over the given output and error streams: it reads the arguments, opens the project,
/// calculates the metrics of the profile over the scope with the [MetricsRunner] of Calculate Metrics, judges the
/// values with the [QualityGate], writes the outputs and closes the project. [MetricsCommand] runs it in the IDE
/// started from the command line; the tests run it in theirs.
///
/// The report (what was measured, the failing values, the files written and the result) goes to the output stream;
/// progress, warnings and errors to the error stream. Every output is written before the exit code is decided, so a
/// build that fails still has its reports. Texts are in the language of the plugin.
///
/// With `--changed-since`, the run measures the files changed since the reference within the scope, as **Only files
/// changed since** does in the IDE ([ChangedFilesScope]), in the Git repositories of the project and the one the
/// project directory is in, which the IDE may not have registered yet. A change without a Java or Kotlin file to
/// measure is no error: the command says so and ends with [ExitCode#OK], so that a pull request that only changes a
/// `README.md` does not fail. A scope without any file to measure, changed or not, is an error ([ExitCode#ERROR]), as
/// it is without the option: over it, every change would pass. Only methods, classes and interfaces are judged: the
/// values of packages, modules, file types and the project cover only the changed files. A baseline is then a run of
/// the whole scope: an element that this run did not measure is not counted as gone, and the baseline is not reported
/// as one of another scope.
///
/// The files measured follow the measurement settings that the project shares ([ProjectRunSettings]), or else those of
/// the IDE ([RunSettings#effective]), as in the IDE; the command says which. With `--fail-on-incomplete`, a
/// metric that failed or is partial ends the command with [ExitCode#INCOMPLETE], unless an error or a failing value
/// gives another code ([#exitCodeOf]).
///
/// With `--update-baseline`, the values of the run beyond a threshold are accepted in `.idea/stau-metro-baseline.xml`
/// as **Create Baseline from This Run** accepts them in the IDE ([BaselineUpdate]), instead of being judged: the command
/// ends with [ExitCode#OK] once the file is written, and with [ExitCode#ERROR] if it cannot be written, which is checked
/// before the project opens. The outputs are written after the update, with the acceptances of the file, as an export
/// of the IDE right after the baseline would be. With `--fail-on-incomplete`, a run where a metric failed or is partial
/// does not update the file and ends with [ExitCode#INCOMPLETE].
///
/// To be run outside the EDT, which it waits for; not in a read action.
public final class HeadlessRun {

    private static final Logger LOG = Logger.getInstance(HeadlessRun.class);

    /// The failing values listed at most, on the output stream and in the Markdown summary; the rest are counted
    static final int MAX_LISTED = 50;
    // The ids of the metrics of a snapshot listed at most in a warning about what was left out of it
    private static final int MAX_LISTED_IDS = 6;
    // Of the lines listed under a heading
    private static final String INDENT = "  ";
    // The column where the description of an option starts in the usage
    private static final int OPTION_WIDTH = 24;

    private final PrintStream out;
    private final PrintStream err;
    private final UnaryOperator<String> environment;

    /// @param out the report
    /// @param err progress, warnings and errors
    public HeadlessRun(@NotNull PrintStream out, @NotNull PrintStream err) {
        this(out, err, System::getenv);
    }

    /// @param environment the value of an environment variable, or `null`: where the links of the Markdown summary
    ///                    point to when `--link-base` is not given
    public HeadlessRun(@NotNull PrintStream out, @NotNull PrintStream err,
                       @NotNull UnaryOperator<String> environment) {
        this.out = out;
        this.err = err;
        this.environment = environment;
    }

    /// Runs the command.
    ///
    /// @param args the arguments after the command name
    /// @return the exit code, which the caller ends the process with
    public @NotNull ExitCode run(@NotNull List<String> args) {
        if (ApplicationManager.getApplication().isDispatchThread()) {
            throw new IllegalStateException("The headless command must not run on the EDT, which it waits for");
        }
        final CommandOptions options;
        try {
            options = CommandOptions.parse(args, environment);
        } catch (UsageException e) {
            err.println(e.getMessage());
            err.println(MetroBundle.message("cli.error.see-help", CommandOptions.COMMAND));
            return ExitCode.ERROR;
        }
        if (options.help()) {
            out.println(usage());
            return ExitCode.OK;
        }
        try {
            return execute(options);
        } catch (CommandException e) {
            if (!e.isReported()) {
                err.println(e.getMessage());
            }
        } catch (RuntimeException | Error e) {
            if (e instanceof ControlFlowException || e instanceof CancellationException) {
                LOG.warn("The headless metrics command was cancelled", e);
            } else {
                LOG.error("The headless metrics command failed", e);
            }
            err.println(MetroBundle.message("metrics.run.failed",
                    Objects.toString(e.getMessage(), e.getClass().getSimpleName())));
        }
        err.println(result(ExitCode.ERROR));
        return ExitCode.ERROR;
    }

    private @NotNull ExitCode execute(@NotNull CommandOptions options) {
        final Path directory = Path.of(options.project()).toAbsolutePath().normalize();
        if (!Files.isDirectory(directory)) {
            throw new CommandException(MetroBundle.message("cli.error.not-a-directory", directory));
        }
        // What can fail without the project is checked before opening it, which takes long
        checkOutputs(options);
        final MetricsRun baseline = options.baseline() == null ? null : readBaseline(path(options.baseline()));
        if (options.updateBaseline()) {
            BaselineUpdate.checkWritable(directory);
        }
        // A name may be that of a project profile, which is known once the project is open: without their file the
        // project has none
        final boolean withProjectProfiles = Files.isRegularFile(
                directory.resolve(Project.DIRECTORY_STORE_FOLDER).resolve(ProjectProfiles.FILE_NAME));
        final Profile early = profile(() -> ProfileArgument.beforeOpening(options.profile(),
                MetricsProfileRepository.getInstance(), withProjectProfiles));
        final ProgressIndicator indicator = new ConsoleProgress(err);
        return ProgressManager.getInstance().runProcess(() -> {
            err.println(MetroBundle.message("cli.progress.opening", directory));
            final Project project = HeadlessProject.open(directory, err, indicator,
                    Duration.ofMinutes(options.timeoutMinutes()));
            try {
                final Profile profile = early != null ? early
                        : Objects.requireNonNull(profile(() -> ProfileArgument.resolve(options.profile(),
                        MetricsProfileRepository.getInstance(),
                        ProjectProfiles.isAvailable(project) ? ProjectProfiles.getInstance(project) : null)));
                return measure(project, directory, options, profile.profile(), profile.metrics(), baseline);
            } finally {
                HeadlessProject.close(project);
            }
        }, indicator);
    }

    private @NotNull ExitCode measure(@NotNull Project project, @NotNull Path directory,
                                      @NotNull CommandOptions options, @NotNull MetricsProfile profile,
                                      @NotNull List<Metric> metrics, @Nullable MetricsRun baseline) {
        if (options.updateBaseline()) {
            BaselineUpdate.checkFormat(project);
        }
        final AnalysisScope within = scope(project, directory, options.scope());
        final String reference = options.changedSince();
        final AnalysisScope scope = reference == null ? within : new ChangedFilesScope(project, reference, within,
                LocalFileSystem.getInstance().refreshAndFindFileByNioFile(directory));
        final MetricsRun run = new MetricsRun();
        err.println(runSettingsLine(ProjectRunSettings.sharedOf(project)));
        if (ProjectRunSettings.isAvailable(project) && ProjectRunSettings.getInstance(project).isReadOnly()) {
            // a file of a newer version, or one that holds no options it can read: the line above is not all of it
            err.println(MetroBundle.message("cli.warning.run-settings.inexact"));
        }
        err.println(MetroBundle.message("cli.progress.calculating", metrics.size(),
                ScopeName.of(scope)));
        if (options.pruneBaseline() && ProjectBaseline.isAvailable(project)) {
            // the file read before the run: its acceptances are older than the run, which may then prune them
            ProjectBaseline.getInstance(project);
        }
        try {
            new MetricsRunner(project, scope).calculateMetrics(metrics, run);
        } catch (ChangedFilesException e) {
            // a reference that is not there, or a history too short: the user's to fix, not a failure of the plugin
            throw new CommandException(e.getReason() == ChangedFilesException.Reason.SHALLOW_CLONE
                    ? MetroBundle.message("cli.error.shallow-clone", e.getMessage()) : e.getMessage(), e);
        }
        run.setOrigin(profile.getName(), scope);
        // a run of some files does not know that an element shares its name with one it did not measure
        run.alignKeys(baseline, ProjectBaseline.acceptancesOf(project));
        // a run of changed files measures part of its scope, which is what a baseline measured, or the same files; a
        // baseline of changed files, part of the scope of the run, which it says below
        final MetricsRun origin = run.withinOrigin();
        if (baseline != null && !run.hasComparableOrigin(baseline)) {
            err.println(MetroBundle.message("snapshot.other.origin",
                    Objects.toString(baseline.getScopeName(), "?"), Objects.toString(baseline.getProjectName(), "?"),
                    Objects.toString(origin.getScopeName(), "?"), Objects.toString(origin.getProjectName(), "?")));
        }
        if (baseline != null && baseline.isPartial()) {
            err.println(MetroBundle.message("cli.warning.baseline-partial",
                    Objects.toString(baseline.getChangedSince(), "?")));
        }
        // the failed and partial metrics, as the Summary lists them
        HotSpotTexts.incompleteMetrics(run, baseline).forEach(err::println);
        if (reference != null && run.getSourceFiles() == 0) {
            checkHasSource(project, within, options.scope());
            return nothingChanged(project, run, profile, baseline, directory, options, reference);
        }
        if (!run.hasResults()) {
            throw new CommandException(MetroBundle.message("profile.metrics.got.no.values", profile.getName()));
        }
        final boolean incomplete = isIncomplete(run);
        BaselineUpdate.Result updated = null;
        boolean pruned = false;
        if (options.updateBaseline()) {
            if (updatesBaseline(options, run)) {
                final String notPruned = options.pruneBaseline() ? BaselineUpdate.whyNotPruned(run) : null;
                if (notPruned != null) {
                    err.println(MetroBundle.message("cli.warning.prune-baseline.skipped", notPruned));
                }
                pruned = options.pruneBaseline() && notPruned == null;
                // before judging, so that the outputs follow the acceptances of the file
                updated = BaselineUpdate.apply(project, directory, run, profile, pruned);
            } else {
                err.println(MetroBundle.message("cli.warning.baseline-not-updated"));
            }
        }
        final JudgedRun judged = judge(project, run, profile, baseline, options);
        final HotSpotReport report = judged.report();
        printHeading(run, profile);
        out.println(MetroBundle.message("cli.report.measured", NumberTexts.formatCount(report.elementCount()),
                NumberTexts.formatCount(Objects.requireNonNullElse(run.getCalculatedMetrics(), Set.of()).size())));
        out.println(report.hasThresholds() && !report.hotSpots().isEmpty()
                ? HotSpotTexts.globalLine(report) : HotSpotTexts.emptySummary(report));

        final boolean written = writeOutputs(judged, locator(run, directory),
                links(options, directory), options.outputs());
        if (options.updateBaseline()) {
            // the thresholds are not judged: every value beyond them was just accepted
            if (updated != null) {
                out.println(updated.total() == 0
                        ? MetroBundle.message("cli.report.baseline-emptied", updated.file())
                        : MetroBundle.message("cli.report.baseline-updated",
                        NumberTexts.formatCount(updated.accepted()), updated.file(),
                        NumberTexts.formatCount(updated.total())));
                if (pruned) {
                    printRemoved(updated.removed());
                }
            }
            final ExitCode exitCode = exitCodeOf(written, ExitCode.OK, incomplete, options.failOnIncomplete());
            out.println(exitCode == ExitCode.OK ? MetroBundle.message("cli.result.baseline-updated", exitCode.code())
                    : result(exitCode));
            return exitCode;
        }
        final QualityGate.Verdict verdict = judged.verdict();
        if (verdict.accepted() > 0) {
            out.println(MetroBundle.message("cli.report.accepted", NumberTexts.formatCount(verdict.accepted()),
                    ProjectBaseline.FILE_NAME));
        }
        if (!verdict.notCompared().isEmpty()) {
            err.println(MetroBundle.message("cli.warning.not-compared", names(verdict.notCompared())));
        }
        printFailures(run, verdict, baseline != null, options.failOnWarnings());
        final ExitCode exitCode = exitCodeOf(written, verdict.exitCode(), incomplete, options.failOnIncomplete());
        out.println(result(exitCode));
        return exitCode;
    }

    // How many acceptances --prune-baseline removed, and which, by metric and element, up to MAX_LISTED
    private void printRemoved(@NotNull List<Acceptance> removed) {
        out.println(MetroBundle.message("cli.report.baseline-pruned", NumberTexts.formatCount(removed.size())));
        for (Acceptance acceptance : removed.subList(0, Math.min(removed.size(), MAX_LISTED))) {
            out.println(INDENT + acceptance.metricId() + " " + acceptance.element());
        }
        if (removed.size() > MAX_LISTED) {
            out.println(INDENT + MetroBundle.message("cli.report.failures.more",
                    NumberTexts.formatCount(removed.size() - MAX_LISTED)));
        }
    }

    /// The exit code of a run that was judged, the first that applies: [ExitCode#ERROR] if an output was not written,
    /// the code of the values that fail ([ExitCode#THRESHOLD_EXCEEDED] or [ExitCode#WORSE_THAN_BASELINE]), and
    /// [ExitCode#INCOMPLETE] if the run is incomplete and `--fail-on-incomplete` was given; else [ExitCode#OK].
    ///
    /// @param written          whether every output was written
    /// @param verdict          the code of the values, [ExitCode#OK] when none fails
    /// @param incomplete       whether a metric failed or is partial in the run ([#isIncomplete])
    /// @param failOnIncomplete whether `--fail-on-incomplete` was given
    static @NotNull ExitCode exitCodeOf(boolean written, @NotNull ExitCode verdict, boolean incomplete,
                                        boolean failOnIncomplete) {
        if (!written) {
            return ExitCode.ERROR;
        }
        if (verdict != ExitCode.OK) {
            return verdict;
        }
        return incomplete && failOnIncomplete ? ExitCode.INCOMPLETE : ExitCode.OK;
    }

    /// Whether `--update-baseline` updates the baseline of the project with this run: not when a metric failed or is
    /// partial in it and `--fail-on-incomplete` was given.
    static boolean updatesBaseline(@NotNull CommandOptions options, @NotNull MetricsRun run) {
        return options.updateBaseline() && !(options.failOnIncomplete() && isIncomplete(run));
    }

    /// Whether a metric failed or is partial in this run, as the Summary and the error stream list them
    /// ([HotSpotTexts#incompleteMetrics]). Those of a baseline do not count: they failed in another run.
    static boolean isIncomplete(@NotNull MetricsRun run) {
        return !run.getFailedMetrics().isEmpty() || !run.getPartialMetrics().isEmpty();
    }

    /// Where the measurement settings of the run came from, the project or the IDE, and the values in effect. The
    /// Gradle scripts are measured only with the scripts, so they are shown so.
    ///
    /// @param shared the settings the project shares; `null` if it shares none, and the IDE's apply
    static @NotNull @Nls String runSettingsLine(@Nullable RunSettings shared) {
        final RunSettings settings = shared != null ? shared : RunSettings.ide();
        return MetroBundle.message(shared != null ? "cli.progress.run-settings.project"
                        : "cli.progress.run-settings.ide",
                onOff(settings.includeGeneratedCode()), onOff(settings.measureKotlinScripts()),
                onOff(settings.measuresGradleScripts()), onOff(settings.measureOtherKotlinPlatforms()));
    }

    private static @NotNull @Nls String onOff(boolean on) {
        return MetroBundle.message(on ? "cli.settings.on" : "cli.settings.off");
    }

    // The hot spots and the values that fail, with the acceptances of .idea/stau-metro-baseline.xml, as the Summary of
    // the IDE hides them. A run of changed files judges only methods, classes and interfaces; neither it nor a run
    // compared with a baseline of changed files resolves a package, a module, a file type or the project, and the
    // latter does not compare with the baseline the elements of the files it did not measure
    private static @NotNull JudgedRun judge(@NotNull Project project, @NotNull MetricsRun run,
                                            @NotNull MetricsProfile profile, @Nullable MetricsRun baseline,
                                            @NotNull CommandOptions options) {
        final Acceptances acceptances = ProjectBaseline.acceptancesOf(project).withProjectKeysOf(run, profile,
                rows -> ProjectRowKeys.ofRows(project, run, rows));
        final boolean partial = options.changedSince() != null;
        return new JudgedRun(run, baseline, profile, acceptances, options,
                HotSpotFinder.find(run, baseline, profile, acceptances, false, partial,
                        baseline != null && baseline.isPartial()),
                QualityGate.judge(run, baseline, profile, options.failOnWarnings(), acceptances, partial));
    }

    // A scope without any file to measure passes whatever changes in it, as a gate that checks nothing: it is an error,
    // not a change without files to measure. The message of a module names those inside it that have some, as the
    // sources of a Gradle project are in the modules of its source sets
    private static void checkHasSource(@NotNull Project project, @NotNull AnalysisScope within,
                                       @NotNull CommandOptions.Scope scope) {
        if (TraversedFiles.hasSource(within)) {
            return;
        }
        final Module module = within.getModule();
        final String inside = module == null ? "" : modulesInside(project, module).stream()
                .filter(other -> TraversedFiles.hasSource(new AnalysisScope(other)))
                .map(Module::getName).sorted().collect(Collectors.joining(", "));
        throw new CommandException(inside.isEmpty()
                ? MetroBundle.message("cli.error.scope-without-sources", scope.argument())
                : MetroBundle.message("cli.error.scope-without-sources.modules", scope.argument(), inside));
    }

    // The other modules with a content root in the directories of the module: shop.app.main and shop.app.test, the
    // source sets of the Gradle project shop.app, or the modules of a Maven parent
    private static @NotNull List<Module> modulesInside(@NotNull Project project, @NotNull Module module) {
        return ReadAction.computeBlocking(() -> {
            final Set<VirtualFile> roots = Set.copyOf(Arrays.asList(
                    ModuleRootManager.getInstance(module).getContentRoots()));
            return Arrays.stream(ModuleManager.getInstance(project).getModules())
                    .filter(other -> !other.equals(module)
                            && Arrays.stream(ModuleRootManager.getInstance(other).getContentRoots())
                            .anyMatch(root -> VfsUtilCore.isUnder(root, roots)))
                    .toList();
        });
    }

    // With --changed-since and no Java or Kotlin file among the changes: nothing to judge, which is no failure. The
    // outputs are written all the same, with no hot spots, so that a step that uploads them finds them. Measuring
    // nothing is not a failed metric either: only one that failed even so makes the run incomplete
    private @NotNull ExitCode nothingChanged(@NotNull Project project, @NotNull MetricsRun run,
                                             @NotNull MetricsProfile profile, @Nullable MetricsRun baseline,
                                             @NotNull Path directory, @NotNull CommandOptions options,
                                             @NotNull String reference) {
        printHeading(run, profile);
        out.println(MetroBundle.message("scope.changed-files.nothing", reference));
        final boolean written = writeOutputs(judge(project, run, profile, baseline, options),
                locator(run, directory), links(options, directory), options.outputs());
        final ExitCode exitCode = exitCodeOf(written, ExitCode.OK, isIncomplete(run), options.failOnIncomplete());
        out.println(result(exitCode));
        return exitCode;
    }

    // What was measured, how and where
    private void printHeading(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        out.println(MetroBundle.message("cli.report.title", PluginVersion.get()));
        out.println(MetroBundle.message("cli.report.project", Objects.toString(run.getProjectName(), "?")));
        out.println(MetroBundle.message("cli.report.scope", Objects.toString(run.getScopeName(), "?")));
        out.println(MetroBundle.message("cli.report.profile", profile.getName()));
    }

    /// A profile with its enabled metrics, read where profiles are edited, as Calculate Metrics reads them.
    private record Profile(@NotNull MetricsProfile profile, @NotNull List<Metric> metrics) {
    }

    /// The profile that the resolution gives in the EDT, with its enabled metrics; `null` if it gives none.
    ///
    /// What the profile has that this version does not follow, such as a metric it does not know, is told on the error
    /// stream. A value that cannot be read is an error, as the run would be judged with another threshold, or without
    /// the metric, and pass.
    ///
    /// @throws CommandException if the profile has a value that cannot be read, or no enabled metric
    private @Nullable Profile profile(@NotNull Supplier<MetricsProfile> resolution) {
        final AtomicReference<Profile> profileRef = new AtomicReference<>();
        inEdt(() -> {
            final MetricsProfile profile = resolution.get();
            profileRef.set(profile == null ? null : new Profile(profile, MetricsRunner.enabledMetrics(profile)));
        });
        final Profile profile = profileRef.get();
        if (profile != null) {
            checkProblems(profile.profile());
        }
        if (profile != null && profile.metrics().isEmpty()) {
            throw new CommandException(MetroBundle.message("profile.has.no.enabled.metrics",
                    profile.profile().getName()));
        }
        return profile;
    }

    // The scope the option names, in the project
    private static @NotNull AnalysisScope scope(@NotNull Project project, @NotNull Path directory,
                                                @NotNull CommandOptions.Scope scope) {
        return switch (scope.kind()) {
            case PROJECT -> new AnalysisScope(project);
            case MODULE -> {
                final String name = Objects.requireNonNull(scope.value());
                final ModuleManager modules = ModuleManager.getInstance(project);
                final Module module = ReadAction.computeBlocking(() -> modules.findModuleByName(name));
                if (module == null) {
                    final String names = ReadAction.computeBlocking(() -> Arrays.stream(modules.getModules())
                            .map(Module::getName).sorted().collect(Collectors.joining(", ")));
                    throw new CommandException(MetroBundle.message("cli.error.unknown-module", name, names));
                }
                yield new AnalysisScope(module);
            }
            case DIRECTORY -> {
                final Path path = directory.resolve(Objects.requireNonNull(scope.value())).normalize();
                final VirtualFile file = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(path);
                final PsiDirectory psiDirectory = file == null || !file.isDirectory() ? null
                        : ReadAction.computeBlocking(() -> ProjectFileIndex.getInstance(project).isInContent(file)
                        ? PsiManager.getInstance(project).findDirectory(file) : null);
                if (psiDirectory == null) {
                    throw new CommandException(MetroBundle.message("cli.error.unknown-directory", path));
                }
                yield new AnalysisScope(psiDirectory);
            }
        };
    }

    // The snapshot to compare with, and a warning for each kind of entry left out of it, as the compare action gives
    private @NotNull MetricsRun readBaseline(@NotNull Path file) {
        if (!Files.isRegularFile(file)) {
            throw new CommandException(MetroBundle.message("cli.error.baseline-missing", file));
        }
        final SnapshotReading reading = SnapshotFile.read(file.toFile());
        final MetricsRun baseline = reading.run();
        if (baseline == null) {
            throw new CommandException(reading.failure() == SnapshotReading.Failure.UNSUPPORTED_FORMAT
                    ? MetroBundle.message("snapshot.read.unsupported-format", file,
                    Objects.toString(reading.format(), "?"), SnapshotFile.FORMAT)
                    : MetroBundle.message("snapshot.read.failed", file));
        }
        if (!reading.unknownMetrics().isEmpty()) {
            err.println(MetroBundle.message("snapshot.reading.unknown-metrics", idList(reading.unknownMetrics())));
        }
        if (reading.unidentifiedMetrics() > 0) {
            err.println(MetroBundle.message("snapshot.reading.unidentified-metrics", reading.unidentifiedMetrics()));
        }
        if (!reading.discardedValues().isEmpty()) {
            err.println(MetroBundle.message("snapshot.reading.discarded-values", idList(
                    reading.discardedValues().entrySet().stream()
                            .map(entry -> entry.getKey() + " (" + entry.getValue() + ")").toList())));
        }
        return baseline;
    }

    /// Checks that no output would replace a file that the command reads, the baseline or the profile, or another
    /// output: a baseline replaced by the run it was compared with accepts in the next run what fails in this one.
    ///
    /// @throws CommandException if one would
    private static void checkOutputs(@NotNull CommandOptions options) {
        final Map<Path, String> taken = new LinkedHashMap<>();
        if (options.baseline() != null) {
            taken.put(path(options.baseline()), "--baseline");
        }
        if (ProfileArgument.isPath(options.profile())) {
            taken.put(path(options.profile()), "--profile");
        }
        for (CommandOptions.Output output : options.outputs()) {
            final Path file = path(output.file());
            taken.forEach((other, option) -> {
                if (isSameFile(file, other)) {
                    throw new CommandException(MetroBundle.message("cli.error.output-taken", file, option));
                }
            });
            taken.put(file, "--output");
        }
    }

    // Also by another name: a link, or another case where the file system ignores it
    private static boolean isSameFile(@NotNull Path file, @NotNull Path other) {
        try {
            return file.equals(other) || Files.exists(file) && Files.exists(other) && Files.isSameFile(file, other);
        } catch (IOException e) {
            return false;
        }
    }

    // The first few, then how many more
    private static @NotNull String idList(@NotNull List<String> entries) {
        final String shown = String.join(", ", entries.subList(0, Math.min(entries.size(), MAX_LISTED_IDS)));
        return entries.size() <= MAX_LISTED_IDS ? shown
                : shown + MetroBundle.message("snapshot.reading.and-more", entries.size() - MAX_LISTED_IDS);
    }

    // Where the files of the Markdown summary link to, or null for plain text. A --link-base that finds no Git working
    // tree says so, when the summary is written; the default of the environment does not
    private @Nullable FileLinks links(@NotNull CommandOptions options, @NotNull Path directory) {
        final FileLinks links = FileLinks.of(options.linkBase(), directory);
        if (links == null && options.linkBaseGiven() && options.linkBase() != null && options.outputs().stream()
                .anyMatch(output -> output.format() == OutputFormat.MARKDOWN)) {
            err.println(MetroBundle.message("cli.warning.link-base.no-repository", directory));
        }
        return links;
    }

    // Where the elements of the run are, relative to the project directory, for the formats of issues and Markdown
    private static @NotNull SourceLocator locator(@NotNull MetricsRun run, @NotNull Path directory) {
        return new PsiSourceLocator(run, LocalFileSystem.getInstance().findFileByNioFile(directory));
    }

    /// @return whether every output was written; each failure is told on the error stream
    private boolean writeOutputs(@NotNull JudgedRun judged, @NotNull SourceLocator locator,
                                 @Nullable FileLinks links,
                                 @NotNull List<CommandOptions.Output> outputs) {
        boolean written = true;
        for (CommandOptions.Output output : outputs) {
            final Path file = path(output.file());
            try {
                final Path parent = file.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                output.format().write(judged, locator, links, file);
                out.println(MetroBundle.message("cli.report.written", file));
            } catch (IOException | RuntimeException e) {
                LOG.warn("The headless metrics command could not write " + file, e);
                final String reason = Objects.toString(e.getMessage(), e.toString());
                err.println(output.format() == OutputFormat.SNAPSHOT
                        ? MetroBundle.message("snapshot.save.failed", file, reason)
                        : MetroBundle.message("export.failed", file, reason));
                written = false;
            }
        }
        return written;
    }

    // The values that fail, worst first, at most MAX_LISTED of them; with a baseline, those judged against it apart
    // from those of the files a baseline of changed files did not measure, judged as without a baseline
    private void printFailures(@NotNull MetricsRun run, @NotNull QualityGate.Verdict verdict, boolean withBaseline,
                               boolean failOnWarnings) {
        final List<QualityGate.Failure> failures = verdict.failures();
        if (failures.isEmpty()) {
            return;
        }
        final List<QualityGate.Failure> listed = failures.subList(0, Math.min(failures.size(), MAX_LISTED));
        if (!withBaseline) {
            printFailures(run, failures, listed, failOnWarnings ? "cli.report.failures.warnings"
                    : "cli.report.failures.errors", false);
            return;
        }
        printFailures(run, failures.stream().filter(QualityGate.Failure::compared).toList(),
                listed.stream().filter(QualityGate.Failure::compared).toList(), "cli.report.failures.baseline", true);
        printFailures(run, failures.stream().filter(failure -> !failure.compared()).toList(),
                listed.stream().filter(failure -> !failure.compared()).toList(),
                failOnWarnings ? "cli.report.failures.warnings.not-compared"
                        : "cli.report.failures.errors.not-compared", false);
    }

    // Some of the values that fail under a heading with how many they are, those listed and how many more; nothing
    // when there are none
    private void printFailures(@NotNull MetricsRun run, @NotNull List<QualityGate.Failure> failures,
                               @NotNull List<QualityGate.Failure> listed, @NotNull @PropertyKey(
                                       resourceBundle = MetroBundle.BUNDLE) String heading, boolean withBaseline) {
        if (failures.isEmpty()) {
            return;
        }
        out.println(MetroBundle.message(heading, NumberTexts.formatCount(failures.size())));
        for (QualityGate.Failure failure : listed) {
            out.println(INDENT + failureLine(run, failure, withBaseline));
        }
        if (failures.size() > listed.size()) {
            out.println(INDENT + MetroBundle.message("cli.report.failures.more",
                    NumberTexts.formatCount(failures.size() - listed.size())));
        }
    }

    /// One failing value: the element, its level, the crossing as the Summary words it and, with a baseline, how the
    /// element was there.
    static @NotNull @Nls String failureLine(@NotNull MetricsRun run, @NotNull QualityGate.Failure failure,
                                            boolean withBaseline) {
        final MetricLevel level = failure.level();
        final String element = ElementNames.of(level, run.getResults(level), null, failure.element());
        final String line = MetroBundle.message("cli.report.failure", element, LevelNames.shortName(level),
                HotSpotTexts.crossing(failure.crossing()));
        if (!withBaseline) {
            return line;
        }
        final String before = switch (failure.baseline()) {
            case NONE -> MetroBundle.message("cli.report.baseline.none");
            case OK -> MetroBundle.message("cli.report.baseline.ok");
            case WARNING -> MetroBundle.message("cli.report.baseline.warning");
            case ERROR -> MetroBundle.message("cli.report.baseline.error");
        };
        return MetroBundle.message("cli.report.failure.with-baseline", line, before);
    }

    /// The text of `--help`: the options are not translated, their descriptions are.
    static @NotNull @Nls String usage() {
        final String command = CommandOptions.COMMAND;
        return String.join("\n",
                MetroBundle.message("cli.usage.synopsis", command),
                "",
                MetroBundle.message("cli.usage.description"),
                "",
                option("<project>", MetroBundle.message("cli.usage.project")),
                option("--profile <profile>", MetroBundle.message("cli.usage.profile",
                        CommandOptions.DEFAULT_PROFILE)),
                option("--scope <scope>", MetroBundle.message("cli.usage.scope")),
                option("--changed-since <ref>", MetroBundle.message("cli.usage.changed-since")),
                option("--output <file>", MetroBundle.message("cli.usage.output")),
                option("--format <format>", MetroBundle.message("cli.usage.format")),
                option("--baseline <file.met>", MetroBundle.message("cli.usage.baseline")),
                option("--fail-on-warnings", MetroBundle.message("cli.usage.fail-on-warnings")),
                option("--fail-on-incomplete", MetroBundle.message("cli.usage.fail-on-incomplete")),
                option("--update-baseline", MetroBundle.message("cli.usage.update-baseline")),
                option("--prune-baseline", MetroBundle.message("cli.usage.prune-baseline")),
                option("--link-base <url>", MetroBundle.message("cli.usage.link-base")),
                option("--timeout <minutes>", MetroBundle.message("cli.usage.timeout",
                        CommandOptions.DEFAULT_TIMEOUT_MINUTES)),
                option("-h, --help", MetroBundle.message("cli.usage.help")),
                "",
                MetroBundle.message("cli.usage.exit-codes"),
                exitCode(ExitCode.OK, MetroBundle.message("cli.usage.exit.0")),
                exitCode(ExitCode.THRESHOLD_EXCEEDED, MetroBundle.message("cli.usage.exit.1")),
                exitCode(ExitCode.WORSE_THAN_BASELINE, MetroBundle.message("cli.usage.exit.2")),
                exitCode(ExitCode.ERROR, MetroBundle.message("cli.usage.exit.3")),
                exitCode(ExitCode.INCOMPLETE, MetroBundle.message("cli.usage.exit.4")),
                INDENT + MetroBundle.message("cli.usage.exit-order"));
    }

    private static @NotNull String option(@NotNull String option, @NotNull String description) {
        return INDENT + option + " ".repeat(Math.max(1, OPTION_WIDTH - option.length())) + description;
    }

    private static @NotNull String exitCode(@NotNull ExitCode exitCode, @NotNull String description) {
        return INDENT + exitCode.code() + INDENT + description;
    }

    static @NotNull @Nls String result(@NotNull ExitCode exitCode) {
        return switch (exitCode) {
            case OK -> MetroBundle.message("cli.result.ok", exitCode.code());
            case THRESHOLD_EXCEEDED -> MetroBundle.message("cli.result.thresholds", exitCode.code());
            case WORSE_THAN_BASELINE -> MetroBundle.message("cli.result.worse", exitCode.code());
            case ERROR -> MetroBundle.message("cli.result.error", exitCode.code());
            case INCOMPLETE -> MetroBundle.message("cli.result.incomplete", exitCode.code());
        };
    }

    private static @NotNull String names(@NotNull Collection<Metric> metrics) {
        return metrics.stream().map(Metric::getDisplayName).sorted().collect(Collectors.joining(", "));
    }

    private void checkProblems(@NotNull MetricsProfile profile) {
        final Map<Boolean, List<ProfileProblem>> problems = profile.getProblems().stream()
                .collect(Collectors.partitioningBy(problem -> problem.kind() == ProfileProblem.Kind.INVALID_VALUE));
        if (!problems.get(false).isEmpty()) {
            err.println(MetroBundle.message("cli.warning.profile-ignored", profile.getName()));
            problems.get(false).forEach(problem -> err.println(INDENT + problem.text()));
        }
        if (!problems.get(true).isEmpty()) {
            throw new CommandException(problems.get(true).stream().map(problem -> "\n" + INDENT + problem.text())
                    .collect(Collectors.joining("",
                            MetroBundle.message("cli.error.profile-invalid", profile.getName()), "")));
        }
    }

    // Relative to the current directory of the process, as an export to a bare file name
    private static @NotNull Path path(@NotNull String file) {
        return Path.of(file).toAbsolutePath().normalize();
    }

    /// Runs the action in the EDT and waits for it; what it throws is thrown here.
    static void inEdt(@NotNull Runnable action) {
        final AtomicReference<RuntimeException> failure = new AtomicReference<>();
        ApplicationManager.getApplication().invokeAndWait(() -> {
            try {
                action.run();
            } catch (RuntimeException e) {
                failure.set(e);
            }
        }, ModalityState.nonModal());
        if (failure.get() != null) {
            throw failure.get();
        }
    }
}
