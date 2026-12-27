package stau.metro.update;

import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;

/// Tells about an update of the plugin in the first project that opens with the new version, or that is open when the
/// IDE loads it without a restart ([UpdateNotice]). Never in the CI command, which must not mark the update as told
/// either: it may share the settings with the IDE of a developer. The platform runs it off the EDT.
public final class UpdateActivity implements ProjectActivity {

    @Override
    public Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> continuation) {
        final Application application = ApplicationManager.getApplication();
        if (!application.isHeadlessEnvironment() && !application.isUnitTestMode()) {
            UpdateNotice.showIfUpdated(project);
        }
        return Unit.INSTANCE;
    }
}
