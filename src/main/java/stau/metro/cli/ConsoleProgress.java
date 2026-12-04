package stau.metro.cli;

import com.intellij.openapi.progress.EmptyProgressIndicator;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

import java.io.PrintStream;

/// The progress indicator of the headless command: it prints the progress of the calculation every tenth, so that a
/// long run shows it is alive in the log of a build. The texts of the steps (each file, say) are not printed.
final class ConsoleProgress extends EmptyProgressIndicator {

    private final PrintStream log;
    // the last tenth printed; -1 before the first
    private int printed = -1;

    ConsoleProgress(@NotNull PrintStream log) {
        this.log = log;
    }

    @Override
    public void setFraction(double fraction) {
        super.setFraction(fraction);
        final int tenth = (int) Math.floor(Math.max(0, Math.min(1, fraction)) * 10);
        if (tenth > printed) {
            printed = tenth;
            log.println(MetroBundle.message("cli.progress.percent", tenth * 10));
        }
    }
}
