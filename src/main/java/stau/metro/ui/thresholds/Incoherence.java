package stau.metro.ui.thresholds;

import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.i18n.MetroBundle;

/// A way in which the limits of a metric contradict each other, with the message that explains it.
enum Incoherence {
    /// Above: the error is not higher than the warning, so it applies first or together with it.
    ABOVE_ERROR_NOT_ABOVE_WARNING("threshold.editor.incoherent.above"),
    /// Below: the error is not lower than the warning, so it applies first or together with it.
    BELOW_ERROR_NOT_BELOW_WARNING("threshold.editor.incoherent.below"),
    /// A limit above is lower than a limit below: every value crosses one of them.
    EVERY_VALUE_FLAGGED("threshold.editor.incoherent.overlap");

    private final String key;

    Incoherence(@PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key) {
        this.key = key;
    }

    @Nls
    String message() {
        return MetroBundle.message(key);
    }
}
