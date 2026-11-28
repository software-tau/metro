package stau.metro.thresholds;

/**
 * How a value compares with the thresholds of its metric; {@link #NONE} when the metric has none.
 */
public enum Severity {
    NONE, OK, WARNING, ERROR;

    public boolean isProblem() {
        return this == WARNING || this == ERROR;
    }
}
