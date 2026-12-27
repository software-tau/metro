package stau.metro.ui.map;

/// What colors a rectangle of the map: the zone of its value, its step in the scale from the lowest value to the
/// highest one when it is not a matter of zones ([MapScale]), or nothing when it has no value.
public enum MapFill { NO_VALUE, INSIDE, WARNING, ERROR, STEP_1, STEP_2, STEP_3, STEP_4, STEP_5 }
