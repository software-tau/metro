package stau.metro.baseline;

import com.intellij.ide.SaveAndSyncHandler;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.project.Project;
import com.intellij.util.concurrency.ThreadingAssertions;
import org.jdom.Element;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;

import java.util.Collection;

/// The acceptances of a project ([Acceptances]): stored by the platform in `.idea/stau-metro-baseline.xml`
/// ([BaselineXml]), so that everyone who opens the project, and a CI job that checks it out, hides the same known hot
/// spots. The platform reads the file again when it changes on disk (a pull, a checkout) and deletes it when there are
/// no acceptances.
///
/// The acceptances are changed in the EDT; [#getAcceptances] may be called from any thread. Each change asks the
/// platform to save the project soon and is told on [BaselineListener#TOPIC].
@Service(Service.Level.PROJECT)
@State(name = ProjectBaseline.COMPONENT_NAME, storages = @Storage(ProjectBaseline.FILE_NAME))
public final class ProjectBaseline implements PersistentStateComponent<Element> {

    /// The file in `.idea/` that holds the acceptances.
    public static final @NonNls String FILE_NAME = "stau-metro-baseline.xml";
    /// The name of the component in the file, whose element holds the acceptances ([BaselineXml]).
    public static final @NonNls String COMPONENT_NAME = "StauMetroBaseline";

    private final Project project;
    private volatile Acceptances acceptances = Acceptances.NONE;

    public ProjectBaseline(@NotNull Project project) {
        this.project = project;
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

    public @NotNull Acceptances getAcceptances() {
        return acceptances;
    }

    /// Accepts the values given, replacing the acceptances of the same metric and element.
    public void accept(@NotNull Collection<Acceptance> accepted) {
        change(acceptances.with(accepted));
    }

    /// Removes the acceptances of the metrics and elements given.
    public void remove(@NotNull Collection<Acceptance.Key> removed) {
        change(acceptances.without(removed));
    }

    /// Replaces every acceptance with the ones given: those the project had before a change that could not be saved.
    public void replace(@NotNull Acceptances replacement) {
        change(replacement);
    }

    /// Accepts every value of the run beyond a threshold of the profile, as [Acceptances#withBaselineOf] says.
    ///
    /// @return the values accepted
    public int createFrom(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        final Acceptances.Baseline baseline = acceptances.withBaselineOf(run, profile);
        change(baseline.acceptances());
        return baseline.accepted();
    }

    private void change(@NotNull Acceptances changed) {
        ThreadingAssertions.assertEventDispatchThread();
        if (changed.equals(acceptances)) {
            return;
        }
        acceptances = changed;
        // A test saves the project when it wants to look at the file
        if (!project.isDefault() && !ApplicationManager.getApplication().isUnitTestMode()) {
            SaveAndSyncHandler.getInstance().scheduleProjectSave(project);
        }
        publish();
    }

    @Override
    public @NotNull Element getState() {
        return BaselineXml.write(acceptances);
    }

    /// Takes the acceptances of the file; when they differ from those in use (the file changed on disk), the
    /// listeners are told, in the EDT.
    @Override
    public void loadState(@NotNull Element state) {
        final Acceptances read = BaselineXml.read(state, project.toString());
        if (read.equals(acceptances)) {
            return;
        }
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

    private void publish() {
        if (!project.isDisposed()) {
            project.getMessageBus().syncPublisher(BaselineListener.TOPIC).baselineChanged();
        }
    }
}
