package stau.metro.core;

/// Where a [MethodMeasure] or a [ClassMeasure] reports the value of the element it is measuring: at most one call,
/// to [#value] or to [#ratio], during that call to `measure`. Reporting nothing means that the element has no value
/// for the metric (it is not the kind of element the metric measures); calling again replaces the earlier value.
///
/// The instance is only valid during the call to `measure` it was passed to, on the thread of the run and inside its
/// read action; it must not be kept. Its methods throw what the [ResultSink] of the run throws.
public interface Measurement {

    /// Reports the value of the element being measured.
    void value(double value);

    /// Reports the value of a ratio metric for the element being measured as a numerator and a denominator, which
    /// are kept apart (see [ResultSink#record(Metric, Object, double, double)]).
    void ratio(double numerator, double denominator);
}
