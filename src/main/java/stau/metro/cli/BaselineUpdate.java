package stau.metro.cli;

import com.intellij.configurationStore.StoreUtil;
import com.intellij.ide.highlighter.ProjectFileType;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.JDOMUtil;
import org.jdom.Element;
import org.jdom.JDOMException;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.baseline.Acceptance;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.BaselineXml;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.ProjectRowKeys;
import stau.metro.settings.ProjectPageName;
import stau.metro.settings.ProjectRunSettings;
import stau.metro.settings.SharedFiles;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/// `--update-baseline`: the acceptances of `.idea/stau-metro-baseline.xml` taken from a run of the command, as
/// **Create Baseline from This Run** takes them in the IDE. The acceptances are changed by the same method
/// ([ProjectBaseline#createFrom], over [Acceptances#withBaselineOf]) and stored by the platform in the same file, so the
/// file is the one the IDE writes for the same run: the acceptances of the elements and metrics the run did not measure
/// stay, with those of elements that no longer exist. With `--prune-baseline`, those of the elements that the run of
/// the whole project no longer finds are removed too, as **Remove Acceptances of Missing Elements** does in the IDE
/// ([ProjectBaseline#removeMissing], over [Acceptances#missingIn]), in the same change and the same save; only when the
/// run can tell ([#whyNotPruned]), which needs measurement settings the project shares.
///
/// The command does not save the settings of the IDE ([MetricsCommand]), so the project is saved here, and the file is
/// read back to tell whether it holds the acceptances: the platform logs a failure to save instead of throwing it. When
/// it does not, the project gets back the acceptances it had, so that closing it, which saves it again, does not write
/// the new ones after the command has reported that it could not.
final class BaselineUpdate {

    private static final Logger LOG = Logger.getInstance(BaselineUpdate.class);

    private BaselineUpdate() {
    }

    /// What the update did.
    ///
    /// @param accepted the values of the run beyond a threshold, all of them accepted now
    /// @param removed  the acceptances of elements the run no longer finds that were removed, by element and then by
    ///                 metric id; none when not asked
    /// @param total    the acceptances of the project after it
    /// @param file     the file that holds them
    record Result(int accepted, @NotNull List<Acceptance> removed, int total, @NotNull Path file) {

        Result {
            removed = List.copyOf(removed);
        }
    }

    /// Why `--prune-baseline` removes nothing with this run, or `null` when it prunes: the run cannot tell which
    /// elements are missing ([Acceptances#undecidable]), or the project does not share its measurement settings, so
    /// those of the IDE the command runs in decided what was measured, which may leave out elements (generated code,
    /// scripts) that the acceptances were made with.
    static @Nullable @Nls String whyNotPruned(@NotNull Project project, @NotNull MetricsRun run) {
        final Acceptances.Undecidable undecidable = Acceptances.undecidable(run);
        if (undecidable != null) {
            return undecidable.text();
        }
        return run.getSettingsSource() == MetricsRun.SettingsSource.SHARED ? null
                : MetroBundle.message("cli.warning.prune-baseline.not-shared",
                SharedFiles.pathOf(project, ProjectRunSettings.FILE_NAME), ProjectPageName.get());
    }

    /// Checks, before the project opens, that the file of the acceptances can be written: in a project stored in
    /// `.idea`, the file if it exists and that directory, where the platform writes and deletes it; else the project
    /// directory, where `.idea` is created, and the `.ipr` files in it, one of which holds the acceptances of a project
    /// stored in a file.
    ///
    /// @param directory the project directory, absolute
    /// @throws CommandException if one of them cannot be written
    static void checkWritable(@NotNull Path directory) {
        final Path ideaDirectory = directory.resolve(Project.DIRECTORY_STORE_FOLDER);
        final Path file = ideaDirectory.resolve(ProjectBaseline.FILE_NAME);
        if (Files.isDirectory(ideaDirectory)) {
            if (!Files.isWritable(ideaDirectory) || Files.exists(file) && !isWritableFile(file)) {
                throw notWritable(file);
            }
            return;
        }
        if (!Files.isWritable(directory)) {
            throw notWritable(file);
        }
        final List<Path> projectFiles;
        try (Stream<Path> children = Files.list(directory)) {
            projectFiles = children.filter(child -> child.getFileName().toString()
                    .endsWith(ProjectFileType.DOT_DEFAULT_EXTENSION)).toList();
        } catch (IOException e) {
            throw notWritable(directory);
        }
        for (Path projectFile : projectFiles) {
            if (!isWritableFile(projectFile)) {
                throw notWritable(projectFile);
            }
        }
    }

    /// Checks, before the run, that the acceptances of the project can change.
    ///
    /// @throws CommandException if their file has a format this version does not know ([ProjectBaseline#isReadOnly])
    static void checkFormat(@NotNull Project project) {
        if (ProjectBaseline.isAvailable(project) && ProjectBaseline.getInstance(project).isReadOnly()) {
            throw new CommandException(ProjectBaseline.readOnlyText(project));
        }
    }

    private static boolean isWritableFile(@NotNull Path file) {
        return Files.isRegularFile(file) && Files.isWritable(file);
    }

    private static @NotNull CommandException notWritable(@NotNull Path file) {
        return new CommandException(MetroBundle.message("cli.error.update-baseline.not-writable", file));
    }

    /// Accepts every value of the run beyond a threshold of the profile, as Create Baseline from This Run does, and,
    /// if asked, removes the acceptances of the elements the run no longer finds; then saves the project and checks
    /// that the file holds the acceptances. To be called outside the EDT, which it waits for. When nothing changes,
    /// the platform leaves the file as it was.
    ///
    /// @param directory the project directory, absolute
    /// @param prune     whether the acceptances of missing elements are removed too (`--prune-baseline`)
    /// @throws CommandException if the file does not hold the acceptances after the save; the project has the
    ///                          acceptances it had before then
    static @NotNull Result apply(@NotNull Project project, @NotNull Path directory, @NotNull MetricsRun run,
                                 @NotNull MetricsProfile profile, boolean prune) {
        // with --scope the run does not know the elements of the same name out of it: looked for outside the EDT
        final Map<MetricLevel, Map<String, String>> projectKeys =
                ProjectRowKeys.ofRows(project, run, Acceptances.beyondThresholds(run, profile));
        final AtomicReference<Integer> accepted = new AtomicReference<>();
        final AtomicReference<List<Acceptance>> removed = new AtomicReference<>(List.of());
        final AtomicReference<Acceptances> before = new AtomicReference<>();
        final AtomicReference<Acceptances> acceptances = new AtomicReference<>();
        HeadlessRun.inEdt(() -> {
            final ProjectBaseline baseline = ProjectBaseline.getInstance(project);
            before.set(baseline.getAcceptances());
            accepted.set(baseline.createFrom(run, profile, projectKeys));
            if (prune) {
                // the elements a baseline changes are the measured ones, which are never missing: either order gives
                // the same acceptances
                removed.set(baseline.removeMissing(run));
            }
            acceptances.set(baseline.getAcceptances());
        });
        StoreUtil.saveSettings(project, false);
        final Path file = fileOf(project, directory);
        final Acceptances expected = Objects.requireNonNull(acceptances.get());
        if (!sameInTheFile(expected, read(file))) {
            HeadlessRun.inEdt(() -> ProjectBaseline.getInstance(project).replace(Objects.requireNonNull(before.get())));
            throw new CommandException(MetroBundle.message("cli.error.update-baseline.not-written", file,
                    HeadlessRun.logFile()));
        }
        return new Result(Objects.requireNonNull(accepted.get()), Objects.requireNonNull(removed.get()),
                expected.size(), file);
    }

    /// Whether the file holds the acceptances, as it writes them: a value it writes alike, such as `-0.0` and `0`,
    /// is the same.
    ///
    /// @param read the acceptances read from the file, or `null` if it could not be read
    static boolean sameInTheFile(@NotNull Acceptances expected, @Nullable Acceptances read) {
        return read != null && JDOMUtil.areElementsEqual(BaselineXml.write(expected), BaselineXml.write(read));
    }

    // In .idea for a project stored in a directory; the .ipr file itself for one stored in a file
    private static @NotNull Path fileOf(@NotNull Project project, @NotNull Path directory) {
        final String projectFile = project.getProjectFilePath();
        if (projectFile == null) {
            return directory.resolve(Project.DIRECTORY_STORE_FOLDER).resolve(ProjectBaseline.FILE_NAME);
        }
        final Path path = Path.of(projectFile);
        return projectFile.endsWith(ProjectFileType.DOT_DEFAULT_EXTENSION) ? path
                : path.resolveSibling(ProjectBaseline.FILE_NAME);
    }

    // The acceptances the file holds, as the platform gives them to ProjectBaseline: none without the file or without
    // the component, which the platform leaves out when there are no acceptances; null if the file cannot be read
    private static @Nullable Acceptances read(@NotNull Path file) {
        if (!Files.exists(file)) {
            return Acceptances.NONE;
        }
        try {
            final Element root = JDOMUtil.load(file);
            for (Element component : root.getChildren("component")) {
                if (ProjectBaseline.COMPONENT_NAME.equals(component.getAttributeValue("name"))) {
                    return BaselineXml.read(component, file.toString());
                }
            }
            return Acceptances.NONE;
        } catch (IOException | JDOMException e) {
            LOG.warn("The baseline " + file + " cannot be read back after --update-baseline", e);
            return null;
        }
    }
}
