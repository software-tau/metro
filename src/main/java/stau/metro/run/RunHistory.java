package stau.metro.run;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.project.Project;
import com.intellij.util.ThrowableRunnable;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.settings.StauMetroConfig;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/// The history of the runs of a project: a snapshot file ([SnapshotFile]) per run, saved after each run when the
/// settings say so ([StauMetroConfig#isSaveHistory]), in the system directory of the IDE (never in the project), one
/// directory per project. It keeps as many runs as the settings say ([StauMetroConfig#getHistoryLimit]), whatever
/// their scope and profile: after each save the oldest beyond the limit are deleted.
///
/// A file is named after the moment of its run in UTC, to the millisecond (`yyyyMMdd-HHmmss-SSS.met`): the name
/// orders the runs and tells a run from the one before it within the same second, which the time stamp in the file,
/// to the second, does not. The runs of one scope and profile ([MetricsRun#sameSeriesAs]) are found by the root
/// element of each file ([SnapshotFile#readHeader]), without reading their values.
@Service(Service.Level.PROJECT)
public final class RunHistory {

    private static final Logger LOG = Logger.getInstance(RunHistory.class);

    @NonNls
    private static final String EXTENSION = ".met";
    private static final DateTimeFormatter NAME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS", Locale.ROOT);
    private static final Pattern FILE_NAME = Pattern.compile("\\d{8}-\\d{6}-\\d{3}\\.met");

    private final Path directory;
    private final BooleanSupplier enabled;
    private final IntSupplier limit;
    // one write at a time: a save picks a free name and prunes
    private final Object lock = new Object();

    /// A run of the history.
    ///
    /// @param file   its snapshot file
    /// @param moment when it was made, to the millisecond
    public record Entry(@NotNull Path file, @NotNull Instant moment) {
    }

    public RunHistory(@NotNull Project project) {
        this(directoryOf(project), () -> StauMetroConfig.getInstance().isSaveHistory(),
                () -> StauMetroConfig.getInstance().getHistoryLimit());
    }

    private RunHistory(@NotNull Path directory, @NotNull BooleanSupplier enabled, @NotNull IntSupplier limit) {
        this.directory = directory;
        this.enabled = enabled;
        this.limit = limit;
    }

    /// A history in the directory, with the settings the suppliers give instead of those of the plugin: for the
    /// tests.
    ///
    /// @param enabled whether a run is saved
    /// @param limit   how many runs are kept
    public static @NotNull RunHistory inDirectory(@NotNull Path directory, @NotNull BooleanSupplier enabled,
                                                  @NotNull IntSupplier limit) {
        return new RunHistory(directory, enabled, limit);
    }

    public static @NotNull RunHistory getInstance(@NotNull Project project) {
        return project.getService(RunHistory.class);
    }

    /// The directory of the history of the project: under the system directory of the IDE, by the hash of the
    /// location of the project, as the IDE keeps its own caches of a project.
    @SuppressWarnings("HardCodedStringLiteral")
    static @NotNull Path directoryOf(@NotNull Project project) {
        return PathManager.getSystemDir().resolve("stau-metro").resolve("history").resolve(project.getLocationHash());
    }

    public @NotNull Path getDirectory() {
        return directory;
    }

    /// Saves a run that has just finished, off the calling thread, if the settings say so. A failure is logged: the
    /// history is a convenience, and the run is shown anyway.
    public void saveInBackground(@NotNull MetricsRun run) {
        if (!enabled.getAsBoolean() || run.getTimestamp() == null || !run.hasResults()) {
            return;
        }
        inBackground(() -> save(run));
    }

    private void inBackground(@NotNull ThrowableRunnable<IOException> write) {
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                write.run();
            } catch (ProcessCanceledException e) {
                throw e;
            } catch (IOException | RuntimeException e) {
                LOG.warn("The run could not be saved in the history " + directory, e);
            }
        });
    }

    /// Saves the run, if the settings say so, and deletes the oldest runs beyond the limit.
    ///
    /// @return the file of the run, or `null` if the history is off or the run has no time stamp
    public @Nullable Path save(@NotNull MetricsRun run) throws IOException {
        final TimeStamp timestamp = run.getTimestamp();
        if (!enabled.getAsBoolean() || timestamp == null) {
            return null;
        }
        synchronized (lock) {
            Files.createDirectories(directory);
            Instant moment = momentOf(timestamp);
            Path file = directory.resolve(nameOf(moment));
            // two runs in the same millisecond: the later one takes the next free one, which keeps the order
            while (Files.exists(file)) {
                moment = moment.plusMillis(1);
                file = directory.resolve(nameOf(moment));
            }
            SnapshotFile.write(run, file.toString());
            prune();
            return file;
        }
    }

    /// Passes a run of the history to another profile, as [#changeProfile], off the calling thread. A failure is
    /// logged, and the run stays in the history with the profile it had.
    public void changeProfileInBackground(@NotNull MetricsRun run, @NotNull MetricsRun renamed) {
        inBackground(() -> changeProfile(run, renamed));
    }

    /// Writes a run that names another profile ([MetricsRun#withProfile]) over the file of the same run, which keeps
    /// its name: the run is from then on in the series of that profile, and no longer in that of the profile it was
    /// made with. Writes nothing if the settings say that no run is saved, or if the history does not have the run.
    ///
    /// @param run     the run as the history has it
    /// @param renamed the same run, with the other profile
    /// @return the file of the run, or `null` if nothing was written
    @Nullable Path changeProfile(@NotNull MetricsRun run, @NotNull MetricsRun renamed) throws IOException {
        final TimeStamp timestamp = run.getTimestamp();
        if (!enabled.getAsBoolean() || timestamp == null) {
            return null;
        }
        final MetricsRun origin = originOf(run);
        synchronized (lock) {
            final Path file = directory.resolve(nameOf(momentOf(timestamp)));
            final MetricsRun header = Files.exists(file) ? SnapshotFile.readHeader(file) : null;
            // of two runs in the same millisecond, the file with their moment is that of the first one
            if (header == null || !header.sameSeriesAs(origin)) {
                return null;
            }
            SnapshotFile.write(renamed, file.toString());
            return file;
        }
    }

    // The caller holds the lock
    private void prune() throws IOException {
        final List<Entry> all = entries();
        final int excess = all.size() - Math.max(1, limit.getAsInt());
        for (int i = 0; i < excess; i++) {
            Files.deleteIfExists(all.get(i).file());
        }
    }

    /// Every run of the history, oldest first.
    public @NotNull List<Entry> entries() {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(directory)) {
            return files.map(RunHistory::entryOf).filter(Objects::nonNull)
                    .sorted(Comparator.comparing(Entry::moment)).toList();
        } catch (IOException e) {
            LOG.warn("Cannot list the history " + directory, e);
            return List.of();
        }
    }

    /// The runs of the history with the scope and the profile of the run ([MetricsRun#sameSeriesAs]), oldest first.
    /// Reads the root element of every file of the history.
    public @NotNull List<Entry> seriesOf(@NotNull MetricsRun run) {
        final MetricsRun origin = originOf(run);
        final List<Entry> series = new ArrayList<>();
        for (Entry entry : entries()) {
            final MetricsRun header = SnapshotFile.readHeader(entry.file());
            if (header != null && header.sameSeriesAs(origin)) {
                series.add(entry);
            }
        }
        return series;
    }

    /// The latest run of the history with the scope and the profile of the run that was made before it: not the run
    /// itself, whose file has its moment, nor one made after it.
    ///
    /// @return `null` if there is none, or the run has no time stamp
    public @Nullable Entry previousOf(@NotNull MetricsRun run) {
        final TimeStamp timestamp = run.getTimestamp();
        if (timestamp == null) {
            return null;
        }
        final Instant moment = momentOf(timestamp);
        final MetricsRun origin = originOf(run);
        final List<Entry> all = entries();
        for (int i = all.size() - 1; i >= 0; i--) {
            final Entry entry = all.get(i);
            if (!entry.moment().isBefore(moment)) {
                continue;
            }
            final MetricsRun header = SnapshotFile.readHeader(entry.file());
            if (header != null && header.sameSeriesAs(origin)) {
                return entry;
            }
        }
        return null;
    }

    /// Whether the entry is the file of the run: it has the moment of the run.
    public static boolean isEntryOf(@NotNull Entry entry, @NotNull MetricsRun run) {
        final TimeStamp timestamp = run.getTimestamp();
        return timestamp != null && entry.moment().equals(momentOf(timestamp));
    }

    /// The moment of a run, to the millisecond, as the name of its file keeps it.
    public static @NotNull Instant momentOf(@NotNull TimeStamp timestamp) {
        return timestamp.moment().toInstant().truncatedTo(ChronoUnit.MILLIS);
    }

    // The profile and the scope of the run, asked once: those of a live scope are asked in a read action
    private static MetricsRun originOf(MetricsRun run) {
        final MetricsRun origin = new MetricsRun();
        origin.setProfileName(run.getProfileName());
        origin.setProfileKey(run.getProfileKey());
        origin.setScopeName(run.getScopeName());
        origin.setScopeKey(run.getScopeKey());
        return origin;
    }

    static @NotNull String nameOf(@NotNull Instant moment) {
        return NAME.format(LocalDateTime.ofInstant(moment, ZoneOffset.UTC)) + EXTENSION;
    }

    // Null for a file that is not a run of the history
    private static @Nullable Entry entryOf(Path file) {
        final String name = file.getFileName().toString();
        if (!FILE_NAME.matcher(name).matches()) {
            return null;
        }
        try {
            final String base = name.substring(0, name.length() - EXTENSION.length());
            return new Entry(file, LocalDateTime.parse(base, NAME).toInstant(ZoneOffset.UTC));
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
