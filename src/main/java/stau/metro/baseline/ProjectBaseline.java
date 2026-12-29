package stau.metro.baseline;

import com.intellij.ide.SaveAndSyncHandler;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.ThreadingAssertions;
import org.jdom.Element;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.core.MetricLevel;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.settings.SharedFile;
import stau.metro.settings.SharedFiles;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/// The acceptances of a project ([Acceptances]): stored by the platform in `.idea/stau-metro-baseline.xml`
/// ([BaselineXml]), so that everyone who opens the project, and a CI job that checks it out, hides the same known hot
/// spots. The platform reads the file again when it changes on disk (a pull, a checkout) and deletes it when there are
/// no acceptances.
///
/// The acceptances are changed in the EDT; [#getAcceptances] may be called from any thread. Each change asks the
/// platform to save the project soon and is told on [BaselineListener#TOPIC].
///
/// Nothing in the file is lost when it is written: until the acceptances change here, the platform gets back what it
/// read; then, the entries that could not be read go after the acceptances as they were. A file in a format this
/// version does not know is never written: its acceptances apply, but they do not change here ([#isReadOnly]). Nor is
/// one that cannot be read, as with a merge conflict, which is not taken for a missing one ([SharedFile]): the
/// acceptances that it had before go on applying.
///
/// When an acceptance is added or changed, here or in the file on disk after it was first read, is kept in memory
/// (not in the file), so that a run that began before then never takes it as of a missing element ([#missingIn]): it
/// may be of an element created since, which that run did not see.
@Service(Service.Level.PROJECT)
@State(name = ProjectBaseline.COMPONENT_NAME, storages = @Storage(ProjectBaseline.FILE_NAME))
public final class ProjectBaseline implements PersistentStateComponent<Element>, Disposable {

    /// The file in `.idea/` that holds the acceptances.
    public static final @NonNls String FILE_NAME = "stau-metro-baseline.xml";
    /// The name of the component in the file, whose element holds the acceptances ([BaselineXml]).
    public static final @NonNls String COMPONENT_NAME = "StauMetroBaseline";

    private static final Logger LOG = Logger.getInstance(ProjectBaseline.class);

    private final Project project;
    private final SharedFile file;
    private volatile Acceptances acceptances = Acceptances.NONE;
    // what else the file has; changed with the acceptances, in the EDT or by the platform when it reads the file
    private volatile FileContent content = FileContent.NONE;
    // when each acceptance was last added or changed, by System.nanoTime(); none for those of the first reading
    private final Map<Acceptance.Key, Long> changedAt = new ConcurrentHashMap<>();
    // whether the file was read once: the acceptances it had then are older than any run of the project
    private volatile boolean loaded = false;

    /// What the file has besides the acceptances.
    ///
    /// @param loaded   the state as it was read, which the platform gets back until the acceptances change here; `null`
    ///                 without a file or once they did
    /// @param unread   the entries that could not be read
    /// @param readOnly whether the file has a format this version does not know
    private record FileContent(@Nullable Element loaded, @NotNull List<Element> unread, boolean readOnly) {

        static final FileContent NONE = new FileContent(null, List.of(), false);
    }

    public ProjectBaseline(@NotNull Project project) {
        this.project = project;
        file = new SharedFile(project, FILE_NAME, COMPONENT_NAME, "shared.file.without.baseline",
                new SharedFile.Store() {
                    @Override
                    public void loadState(@NotNull Element state) {
                        ProjectBaseline.this.loadState(state);
                    }

                    @Override
                    public void readabilityChanged() {
                        publish();
                    }
                }, this);
    }

    @Override
    public void dispose() {
        // only the parent of what follows the file
    }

    public static @NotNull ProjectBaseline getInstance(@NotNull Project project) {
        return project.getService(ProjectBaseline.class);
    }

    /// Whether the project can hold acceptances: not the default project, which is only a template.
    public static boolean isAvailable(@Nullable Project project) {
        return project != null && !project.isDefault() && !project.isDisposed();
    }

    /// @return the acceptances of the project; none when it cannot hold them ([#isAvailable])
    public static @NotNull Acceptances acceptancesOf(@Nullable Project project) {
        return isAvailable(project) ? getInstance(project).getAcceptances() : Acceptances.NONE;
    }

    /// Whether the file of a project that can hold acceptances ([#isAvailable]) was read already, so that asking for
    /// the acceptances does not wait for it. It does not ask for them.
    public static boolean isRead(@NotNull Project project) {
        return project.getServiceIfCreated(ProjectBaseline.class) != null;
    }

    /// Whether the acceptances of the project can change here: it can hold them ([#isAvailable]) and its file is not
    /// one that is kept as it is ([#isReadOnly]).
    public static boolean isWritable(@Nullable Project project) {
        return isAvailable(project) && !getInstance(project).isReadOnly();
    }

    /// Whether the file has a format this version does not know, or cannot be read ([SharedFile#isDamaged]): writing it
    /// could lose something, so every change of the acceptances is ignored. The callers ask first, to say why
    /// ([#readOnlyText]).
    public boolean isReadOnly() {
        return file.isDamaged() || content.readOnly();
    }

    /// The file, which tells whether it can be read.
    public @NotNull SharedFile getFile() {
        return file;
    }

    /// Why the acceptances of a project that [#isReadOnly] do not change, in the language of the plugin.
    public static @NotNull @Nls String readOnlyText(@NotNull Project project) {
        final String problem = getInstance(project).file.problem();
        return problem != null ? problem
                : MetroBundle.message("project.file.unknown-format", SharedFiles.pathOf(project, FILE_NAME));
    }

    public @NotNull Acceptances getAcceptances() {
        return acceptances;
    }

    /// Accepts the values given, replacing the acceptances of the same metric and element.
    public void accept(@NotNull Collection<Acceptance> accepted) {
        change(acceptances.with(accepted));
    }

    /// Accepts the values given, as [#accept(Collection)], and removes in the same change the acceptances that they
    /// take the place of: those that the same elements had under another key ([MetricsRun#possibleKeys]).
    public void accept(@NotNull Collection<Acceptance> accepted, @NotNull Collection<Acceptance.Key> replaced) {
        change(acceptances.without(replaced).with(accepted));
    }

    /// Removes the acceptances of the metrics and elements given.
    public void remove(@NotNull Collection<Acceptance.Key> removed) {
        change(acceptances.without(removed));
    }

    /// Replaces every acceptance with the ones given: those with a baseline taken from a run
    /// ([Acceptances#withBaselineOf]), or those the project had before a change that could not be saved.
    public void replace(@NotNull Acceptances replacement) {
        change(replacement);
    }

    /// Undoes a change of the acceptances, as [Acceptances#undoing] says: what changed again since then stays as it is
    /// now.
    ///
    /// @param before the acceptances before the change
    /// @param after  those that the change left
    public void undo(@NotNull Acceptances before, @NotNull Acceptances after) {
        change(acceptances.undoing(before, after));
    }

    /// Accepts every value of the run beyond a threshold of the profile, as [Acceptances#withBaselineOf] says.
    ///
    /// @return the values accepted
    public int createFrom(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        return createFrom(run, profile, Map.of());
    }

    /// Accepts every value of the run beyond a threshold of the profile under the key that its element has in the whole
    /// project, as [Acceptances#withBaselineOf(MetricsRun, MetricsProfile, Map)] says.
    ///
    /// @param projectKeys the keys of [stau.metro.run.ProjectRowKeys#ofRows] for the elements beyond a threshold
    /// @return the values accepted
    public int createFrom(@NotNull MetricsRun run, @NotNull MetricsProfile profile,
                          @NotNull Map<MetricLevel, Map<String, String>> projectKeys) {
        final Acceptances.Baseline baseline = acceptances.withBaselineOf(run, profile, projectKeys);
        change(baseline.acceptances());
        return baseline.accepted();
    }

    /// The acceptances of the elements that the run no longer finds, as [Acceptances#missingIn] says, but for those
    /// added or changed after the run began ([MetricsRun#getStartedAt]), which may be of elements created since; when
    /// it is not known when the run began, only those of the first reading of the file. None when the run cannot tell
    /// ([Acceptances#undecidable]).
    public @NotNull List<Acceptance> missingIn(@NotNull MetricsRun run) {
        final Long startedAt = run.getStartedAt();
        return acceptances.missingIn(run).stream().filter(acceptance -> {
            final Long changed = changedAt.get(acceptance.key());
            return changed == null || startedAt != null && changed - startedAt < 0;
        }).toList();
    }

    /// Removes the acceptances of the elements that a run of the whole project no longer finds ([#missingIn]);
    /// nothing for any other run.
    ///
    /// @return the acceptances removed, by element and then by metric id; none if the file cannot change
    public @NotNull List<Acceptance> removeMissing(@NotNull MetricsRun run) {
        final List<Acceptance> missing = missingIn(run);
        final Acceptances pruned = acceptances.without(missing.stream().map(Acceptance::key).toList());
        change(pruned);
        return acceptances.equals(pruned) ? missing : List.of();
    }

    /// Gives back acceptances removed before, but for those of a metric and element accepted again since then, which
    /// stay as they are now.
    public void restore(@NotNull Collection<Acceptance> removed) {
        change(acceptances.with(removed.stream().filter(acceptance -> acceptances.get(acceptance.key()) == null)
                .toList()));
    }

    private void change(@NotNull Acceptances changed) {
        ThreadingAssertions.assertEventDispatchThread();
        if (changed.equals(acceptances)) {
            return;
        }
        if (!file.checkReadable()) {
            LOG.warn("The acceptances of " + project + " are not changed: " + FILE_NAME + " cannot be read");
            return;
        }
        if (isReadOnly()) {
            LOG.warn("The acceptances of " + project + " are not changed: " + FILE_NAME + " has a format that this "
                    + "version of Stau Metro does not know, so it is kept as it is");
            return;
        }
        content = new FileContent(null, content.unread(), false);
        stampChanges(acceptances, changed);
        acceptances = changed;
        // A test saves the project when it wants to look at the file
        if (!project.isDefault() && !ApplicationManager.getApplication().isUnitTestMode()) {
            SaveAndSyncHandler.getInstance().scheduleProjectSave(project);
        }
        publish();
    }

    @Override
    public @NotNull Element getState() {
        final FileContent current = content;
        return file.toSave(current.loaded() != null ? current.loaded().clone()
                : BaselineXml.write(acceptances, current.unread()));
    }

    /// Takes the acceptances of the file; when they differ from those in use after the first reading (the file changed
    /// on disk), the listeners are told, in the EDT. While the file cannot be read, those of before stay.
    ///
    /// The first reading tells nobody: the platform does it while it creates the service, which nobody has yet, so
    /// there is nothing to bring up to date, and a listener told then, in the EDT, would ask for the service inside its
    /// own creation and wait for itself forever.
    @Override
    public void loadState(@NotNull Element state) {
        if (!file.accept(state, () -> take(state))) {
            loaded = true;
        }
    }

    private void take(@NotNull Element state) {
        final BaselineXml.Reading reading = BaselineXml.reading(state, project.toString());
        final Acceptances read = reading.acceptances();
        content = new FileContent(state.getChildren().isEmpty() && !reading.unknownFormat() ? null : state.clone(),
                reading.unread(), reading.unknownFormat());
        final boolean firstReading = !loaded;
        loaded = true;
        if (read.equals(acceptances)) {
            return;
        }
        if (firstReading) {
            acceptances = read;
            return;
        }
        stampChanges(acceptances, read);
        acceptances = read;
        if (ApplicationManager.getApplication().isDispatchThread()) {
            publish();
        } else {
            ApplicationManager.getApplication().invokeLater(this::publish, project.getDisposed());
        }
    }

    @Override
    public void noStateLoaded() {
        loadState(new Element("state"));
    }

    // The acceptances added or changed from one to the other are stamped with now
    private void stampChanges(@NotNull Acceptances before, @NotNull Acceptances after) {
        final long now = System.nanoTime();
        for (Acceptance acceptance : after.all()) {
            if (!acceptance.equals(before.get(acceptance.key()))) {
                changedAt.put(acceptance.key(), now);
            }
        }
    }

    private void publish() {
        if (!project.isDisposed()) {
            project.getMessageBus().syncPublisher(BaselineListener.TOPIC).baselineChanged();
        }
    }
}
