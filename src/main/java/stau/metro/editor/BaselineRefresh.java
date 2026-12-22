package stau.metro.editor;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.baseline.BaselineListener;
import stau.metro.baseline.ProjectBaseline;

import java.util.concurrent.atomic.AtomicBoolean;

/// Highlights the open files of a project again when its accepted hot spots change: the inspection does not report
/// them, nor do the hints of the values beyond a threshold show them. Registered in `plugin.xml` as a listener of
/// [BaselineListener#TOPIC] of each project.
public final class BaselineRefresh implements BaselineListener {

    private static final @NonNls String REASON = "Stau Metro accepted hot spots changed";

    private final Project project;

    public BaselineRefresh(@NotNull Project project) {
        this.project = project;
    }

    @Override
    public void baselineChanged() {
        if (!project.isDisposed()) {
            EditorRefresh.restart(project, REASON);
        }
    }

    /// Reads the acceptances of the project in a thread of the pool, outside any read action, and then highlights its
    /// open files again if that changes what they show: the first reading tells no listener. Once per project; it
    /// returns at once.
    static void readLater(@NotNull Project project) {
        if (!project.getService(FirstReading.class).asked.compareAndSet(false, true)) {
            return;
        }
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            if (!project.isDisposed()
                    && (!ProjectBaseline.acceptancesOf(project).isEmpty() || !ProjectBaseline.isWritable(project))) {
                EditorRefresh.restart(project, REASON);
            }
        });
    }

    /// Whether the first reading of the acceptances of a project was asked for already.
    @Service(Service.Level.PROJECT)
    static final class FirstReading {

        private final AtomicBoolean asked = new AtomicBoolean();
    }
}
