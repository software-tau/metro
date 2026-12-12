package stau.metro.cli;

/// The exit codes of the headless command, as the README documents them. When several apply, the command ends with the
/// first in this order: [#ERROR], then [#WORSE_THAN_BASELINE] if a value that fails was compared with a baseline, or
/// else [#THRESHOLD_EXCEEDED], then [#INCOMPLETE].
public enum ExitCode {

    /// Done: no value fails; with `--update-baseline`, the baseline of the project is written.
    OK(0),
    /// Some value is beyond an error threshold of the profile (or beyond a warning threshold, when warnings fail too),
    /// and no value that fails was compared with a baseline. Either there is no baseline, or the baseline measured
    /// only the files changed since a reference and the values that fail are in other files ([QualityGate]).
    THRESHOLD_EXCEEDED(1),
    /// With a baseline, some value is beyond a threshold it was not beyond in the baseline.
    WORSE_THAN_BASELINE(2),
    /// A usage or execution error: nothing was judged, or an output (or, with `--update-baseline`, the baseline of the
    /// project) could not be written.
    ERROR(3),
    /// With `--fail-on-incomplete`, some metric failed or is partial in the run, and no value fails (or, with
    /// `--update-baseline`, the baseline was not updated): the codes above go first.
    INCOMPLETE(4);

    private final int code;

    ExitCode(int code) {
        this.code = code;
    }

    /// The number the process exits with.
    public int code() {
        return code;
    }
}
