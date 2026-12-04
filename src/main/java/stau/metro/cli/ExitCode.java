package stau.metro.cli;

/// The exit codes of the headless command, as the README documents them.
public enum ExitCode {

    /// Done: no value fails.
    OK(0),
    /// Without a baseline, some value is beyond an error threshold of the profile (or beyond a warning threshold, when
    /// warnings fail too).
    THRESHOLD_EXCEEDED(1),
    /// With a baseline, some value is beyond a threshold it was not beyond in the baseline.
    WORSE_THAN_BASELINE(2),
    /// A usage or execution error: nothing was judged, or an output could not be written.
    ERROR(3);

    private final int code;

    ExitCode(int code) {
        this.code = code;
    }

    /// The number the process exits with.
    public int code() {
        return code;
    }
}
