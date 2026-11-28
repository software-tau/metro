package stau.metro.hotspots;

/**
 * How a hot spot compares with the snapshot: new (it was not a hot spot), worse (higher severity or more metrics
 * beyond a threshold) or neither. Only the metrics that both runs have are compared.
 */
public enum Change {
    NONE, NEW, WORSE
}
