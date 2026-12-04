package stau.metro.cli;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ApplicationStarter;
import com.intellij.openapi.application.ex.ApplicationEx;
import com.intellij.openapi.diagnostic.Logger;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/// The headless command `stau-metro`, which the IDE launcher starts instead of the IDE:
/// `idea.sh stau-metro <project> [options]` (`idea64.exe` on Windows). It calculates the metrics of a profile over a
/// project without a user interface, writes them to files and ends the process with an [ExitCode], for continuous
/// integration. [HeadlessRun] does the work; this class only starts it and exits.
///
/// The platform calls [#main] off the EDT ([#getRequiredModality]). The IDE starts headless only when the JVM has
/// `-Djava.awt.headless=true` (the platform knows only its own commands as headless); [#isHeadless] lets the command
/// run then. Saving the settings is turned off, as the inspector of the platform does, so that the run does not change
/// the configuration of the IDE; closing the project still stores its workspace (`.idea/workspace.xml`).
public final class MetricsCommand implements ApplicationStarter {

    private static final Logger LOG = Logger.getInstance(MetricsCommand.class);

    @Override
    public int getRequiredModality() {
        return NOT_IN_EDT;
    }

    @Override
    public boolean isHeadless() {
        return true;
    }

    /// @param args the command line, starting with the name of the command
    @Override
    public void main(@NotNull List<String> args) {
        ExitCode exitCode = ExitCode.ERROR;
        try {
            if (ApplicationManager.getApplication() instanceof ApplicationEx application) {
                application.setSaveAllowed(false);
            }
            exitCode = new HeadlessRun(System.out, System.err).run(args.subList(Math.min(1, args.size()), args.size()));
        } catch (Throwable t) {
            LOG.error("The headless metrics command failed", t);
        } finally {
            System.out.flush();
            System.err.flush();
            ApplicationManager.getApplication().exit(true, true, false, exitCode.code());
        }
    }
}
