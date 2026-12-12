package stau.metro.cli;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ApplicationStarter;
import com.intellij.openapi.application.ex.ApplicationEx;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.util.TimeoutUtil;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.concurrent.TimeUnit;

/// The headless command `stau-metro`, which the IDE launcher starts instead of the IDE:
/// `idea.sh stau-metro <project> [options]` (`idea64.exe` on Windows). It calculates the metrics of a profile over a
/// project without a user interface, writes them to files and ends the process with an [ExitCode], for continuous
/// integration. [HeadlessRun] does the work; this class only starts it and exits.
///
/// The platform calls [#main] off the EDT ([#getRequiredModality]). The IDE starts headless only when the JVM has
/// `-Djava.awt.headless=true` (the platform knows only its own commands as headless); [#isHeadless] lets the command
/// run then. Saving the settings is turned off, as the inspector of the platform does, so that the run does not change
/// the configuration of the IDE; closing the project still stores its workspace (`.idea/workspace.xml`), and
/// `--update-baseline` saves the project to write its acceptances ([BaselineUpdate]).
public final class MetricsCommand implements ApplicationStarter {

    private static final Logger LOG = Logger.getInstance(MetricsCommand.class);
    // How long the IDE has to exit after the command, closing the project and flushing its caches, before it is halted
    private static final long HALT_AFTER_SECONDS = 120;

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
            // Armed first, in case exit itself blocks
            haltIfStillRunning(exitCode);
            ApplicationManager.getApplication().exit(true, true, false, exitCode.code());
        }
    }

    // Outside the EDT, exit only queues the exit for the EDT: an EDT that does not respond (what the time limit of the
    // command reports, among others) would keep the process, and the CI job, alive. A daemon thread ends the JVM with
    // the exit code if it is still running after a while; a normal exit ends it, and the thread with it, long before.
    // Halting skips the shutdown hooks, which is acceptable here: the outputs are written and flushed, the settings
    // are not saved by this command, and caches left unflushed are checked and rebuilt by the next start of the IDE.
    private static void haltIfStillRunning(@NotNull ExitCode exitCode) {
        final Thread watchdog = new Thread(() -> {
            TimeoutUtil.sleep(TimeUnit.SECONDS.toMillis(HALT_AFTER_SECONDS));
            LOG.warn("The IDE did not exit in " + HALT_AFTER_SECONDS + " s after the headless metrics command: halting");
            System.out.flush();
            System.err.flush();
            Runtime.getRuntime().halt(exitCode.code());
        }, "Stau Metro exit watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }
}
