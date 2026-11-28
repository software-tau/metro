package stau.metro.profile;

/**
 * How a profile sets one threshold of a metric: inherit the reference value of the metrics catalog, use its own
 * value, or switch the threshold off. Own values of ratio metrics are percentages, as shown in the UI.
 */
public sealed interface ThresholdSetting {

    ThresholdSetting INHERIT = new Inherit();
    ThresholdSetting OFF = new Off();

    record Inherit() implements ThresholdSetting {
    }

    record Custom(double value) implements ThresholdSetting {
    }

    record Off() implements ThresholdSetting {
    }
}
