package stau.metro.profile;

import org.jetbrains.annotations.NotNull;

/**
 * Told, on the application message bus, that a stored profile was saved or reloaded from disk.
 */
public interface ProfileChangeListener {

    void profileChanged(@NotNull String profileName);
}
