package stau.metro.cli;

import com.intellij.openapi.progress.EmptyProgressIndicator;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

import java.io.PrintStream;

/// The progress indicator of the headless command: it prints the progress of the calculation every tenth, so that a
/// long run shows it is alive in the log of a build. The texts of the steps (each file, say) are not printed.
///
/// Nothing is printed before [#calculationStarts]: the IDE reports its own work to the same indicator while the project
/// opens, such as reading a JDK it had not seen, as happens on every clean machine. That would be taken for the
/// calculation, which then had no progress left to print.
final class ConsoleProgress extends EmptyProgressIndicator {

    private final PrintStream log;
    // whether the metrics are being calculated; before that, the progress is of the IDE
    private volatile boolean calculating = false;
    // the last tenth printed; -1 before the first
    private int printed = -1;

    ConsoleProgress(@NotNull PrintStream log) {
        this.log = log;
    }

    /// From now on the progress is that of the calculation.
    void calculationStarts() {
        calculating = true;
    }

    @Override
    public void setFraction(double fraction) {
        super.setFraction(fraction);
        if (!calculating) {
            return;
        }
        final int tenth = (int) Math.floor(Math.max(0, Math.min(1, fraction)) * 10);
        if (tenth > printed) {
            printed = tenth;
            log.println(MetroBundle.message("cli.progress.percent", tenth * 10));
        }
    }
}
