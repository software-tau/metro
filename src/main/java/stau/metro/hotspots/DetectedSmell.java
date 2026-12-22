package stau.metro.hotspots;

import org.jetbrains.annotations.NotNull;

import java.util.List;

/// A design smell of an element, with the values that show it.
///
/// @param evidence the conditions of the rule that the element meets, in the order of the rule: for a rule with
///                 alternatives, those of the first one that it meets
public record DetectedSmell(@NotNull DesignSmell smell, @NotNull List<Evidence> evidence) {

    /// A condition of the rule and the value of the element that meets it.
    public record Evidence(@NotNull DesignSmell.Condition condition, double value) {
    }

    public DetectedSmell {
        evidence = List.copyOf(evidence);
    }
}
