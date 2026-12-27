package stau.metro.projectview;

import com.intellij.ide.projectView.ProjectView;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.concurrency.ThreadingAssertions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.baseline.Acceptances;
import stau.metro.baseline.BaselineListener;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.profile.MetricsProfile;
import stau.metro.run.MetricsRun;
import stau.metro.run.MetricsRunListener;
import stau.metro.settings.StauMetroConfig;

import java.util.concurrent.Future;
import java.util.function.Function;

/// The hot spots that the Project view marks ([HotSpotDecorator]) when the settings say so
/// ([StauMetroConfig#isMarkHotSpotsInProjectView]): those of the last run with results that finished in the IDE
/// ([MetricsRunListener], through [HotSpotMarksRunListener]), without the values the acceptances of the project cover.
///
/// When a run finishes, its hot spots and the nodes they are in ([HotSpotPlaces]) are found off the EDT, in a read
/// action; the run is not kept. When the acceptances of the project change, those hot spots are only filtered again,
/// off the EDT too. Each time the marks ([Marks]) change the Project view is refreshed; it only looks them up. The
/// thresholds are those of the profile when the run finished: a change of the profile shows from the next run.
///
/// With the option off nothing is kept. Switched on, it starts with the newest run that a results tab shows, if there
/// is one ([#optionChangedInOpenProjects]); otherwise the marks of the next run are the first ones. The hot spots and
/// the work in progress are touched in the EDT only; the marks are read from any thread. Created with the first run
/// while the option is on, and disposed with the project.
@Service(Service.Level.PROJECT)
public final class HotSpotMarks implements Disposable {

    // What the two kinds of work in progress are coalesced by: a newer one of a kind cancels the older one
    private final Object placing = new Object();

    private final Project project;
    private volatile Marks marks = Marks.NONE;
    // The hot spots of the last run, while the option is on; in the EDT
    private HotSpotPlaces places = HotSpotPlaces.NONE;
    // The filtering asked for last, and its task: one that ends after a newer one was asked is dropped; in the EDT
    private int filtering = 0;
    private @Nullable Future<?> filterTask = null;
    private boolean disposed = false;

    public HotSpotMarks(@NotNull Project project) {
        this.project = project;
        // told in the EDT (ProjectBaseline)
        project.getMessageBus().connect(this).subscribe(BaselineListener.TOPIC, this::filter);
    }

    public static @NotNull HotSpotMarks getInstance(@NotNull Project project) {
        return project.getService(HotSpotMarks.class);
    }

    /// The marks of the Project view now; [Marks#NONE] without a run or with the option off.
    @NotNull Marks getMarks() {
        return marks;
    }

    /// Marks the hot spots of a run that has just finished, or that is shown when the option goes on, in place of those
    /// of the run before, if the option is on.
    void runFinished(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
        ThreadingAssertions.assertEventDispatchThread();
        if (!isOn()) {
            return;
        }
        // The run is held by this task only, until it ends
        ReadAction.nonBlocking(() -> HotSpotPlaces.of(project, run, profile))
                .expireWith(this)
                .coalesceBy(placing)
                .finishOnUiThread(ModalityState.defaultModalityState(), found -> {
                    // the option went off meanwhile
                    if (isOn()) {
                        placed(found);
                    }
                })
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    // The hot spots of a run and their nodes were found, in the EDT; empty when it has none
    void placed(@NotNull HotSpotPlaces found) {
        places = found;
        filter();
    }

    // The option was switched off: the marks go at once
    private void switchedOff() {
        final boolean marked = !marks.isEmpty();
        places = HotSpotPlaces.NONE;
        filtering++;
        marks = Marks.NONE;
        if (marked) {
            refreshProjectView();
        }
    }

    /// A run whose hot spots are marked, with the profile it was calculated with.
    public record RunToMark(@NotNull MetricsRun run, @NotNull MetricsProfile profile) {
    }

    /// The option was switched on or off: the projects open follow it at once. In the EDT.
    ///
    /// @param shown gives the run to mark in a project from now on, the newest one that its results tabs show, as no
    ///              run is kept here while the option is off; `null` for none, and then the next run brings the marks
    public static void optionChangedInOpenProjects(@NotNull Function<@NotNull Project, @Nullable RunToMark> shown) {
        ThreadingAssertions.assertEventDispatchThread();
        for (Project project : ProjectManager.getInstance().getOpenProjects()) {
            if (project.isDisposed()) {
                continue;
            }
            if (isOn()) {
                final RunToMark toMark = shown.apply(project);
                if (toMark != null) {
                    getInstance(project).runFinished(toMark.run(), toMark.profile());
                }
            } else {
                final HotSpotMarks service = project.getServiceIfCreated(HotSpotMarks.class);
                if (service != null) {
                    service.switchedOff();
                }
            }
        }
    }

    private static boolean isOn() {
        return StauMetroConfig.getInstance().isMarkHotSpotsInProjectView();
    }

    // Works out the marks of the hot spots with the acceptances of now, off the EDT
    private void filter() {
        ThreadingAssertions.assertEventDispatchThread();
        final HotSpotPlaces current = places;
        // before returning too: with nothing to mark, one still in progress has the marks of an older run
        final int request = ++filtering;
        if (disposed || current.isEmpty() && marks.isEmpty()) {
            return;
        }
        final Acceptances acceptances = ProjectBaseline.acceptancesOf(project);
        final ModalityState modality = ModalityState.defaultModalityState();
        filterTask = AppExecutorUtil.getAppExecutorService().submit(() -> {
            final Marks computed = current.marks(acceptances);
            ApplicationManager.getApplication().invokeLater(() -> {
                if (request == filtering && !disposed) {
                    marks = computed;
                    refreshProjectView();
                }
            }, modality, project.getDisposed());
        });
    }

    private void refreshProjectView() {
        if (!project.isDisposed()) {
            ProjectView.getInstance(project).refresh();
        }
    }

    /// The hot spots kept: for the tests.
    @TestOnly
    @NotNull HotSpotPlaces getPlaces() {
        return places;
    }

    /// The last filtering asked for, to wait for: for the tests.
    @TestOnly
    @Nullable Future<?> getFilterTask() {
        return filterTask;
    }

    @Override
    public void dispose() {
        disposed = true;
        places = HotSpotPlaces.NONE;
        marks = Marks.NONE;
    }
}
