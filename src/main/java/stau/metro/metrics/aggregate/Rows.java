package stau.metro.metrics.aggregate;

/**
 * Which rows a {@link PercentJavadocedCalculator} posts. The project row always exists, whatever the policy.
 */
public enum Rows {
    /** Every Java file gives its module a row, so a module without elements to count posts 0/0. */
    PER_JAVA_FILE,
    /** Only the packages or modules with an element counted get a row. */
    PER_COUNTED_ELEMENT
}
