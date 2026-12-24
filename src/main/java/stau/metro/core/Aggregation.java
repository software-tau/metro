package stau.metro.core;

/// How the values of a metric combine when a result row stands for several elements, and how a value is shown.
///
/// Every [Metric] has exactly one aggregation. It is plain data, safe to read from any thread. Whether a package
/// metric also includes its subpackages is a separate flag, [Metric#isRecursive()].
public enum Aggregation {

    /// A count of elements (methods per class, lines per file) that adds up: the total over a set of rows is the sum
    /// of their values. Shown as an integer; values are not negative. Counts are the only ones a result totals, but
    /// for the recursive ones, whose rows include one another.
    SUM,

    /// A value that is the mean of something else, such as the average complexity of the methods of a class. Rows
    /// are averaged, never added up. Shown with two decimals; any value is allowed.
    AVERAGE,

    /// The proportion of a subset in a larger set (comment ratio). The numerators and denominators of the rows are
    /// accumulated separately, and the value is shown as a percentage. The value is stored as a fraction, not as a
    /// percentage.
    RATIO,

    /// A number that means something only by comparison (Halstead measures, nesting depth) and cannot be combined
    /// across rows: no total, no average. Shown as an integer when it is whole and with two decimals otherwise.
    NONE
}
