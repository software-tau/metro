package stau.metro.profile;

import org.jetbrains.annotations.NotNull;

/**
 * Told, on the application message bus, that another profile was selected: the one Calculate Metrics uses next and
 * whose thresholds the editor shows.
 */
public interface ProfileSelectionListener {

    void profileSelected(@NotNull MetricsProfile profile);
}
