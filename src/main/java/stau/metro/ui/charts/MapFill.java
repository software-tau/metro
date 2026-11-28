package stau.metro.ui.charts;

/// What colours a rectangle of the map: the zone of its value, its quintile when the metric has no thresholds,
/// or nothing when it has no value.
enum MapFill { NO_VALUE, INSIDE, WARNING, ERROR, Q1, Q2, Q3, Q4, Q5 }
