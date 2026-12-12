package stau.metro.settings;

import com.intellij.util.messages.Topic;

/// Told, on the message bus of a project, that the measurement settings it shares ([ProjectRunSettings]) changed:
/// shared, changed or no longer shared in the settings, or the file changed on disk. In any thread.
public interface RunSettingsListener {

    @Topic.ProjectLevel
    Topic<RunSettingsListener> TOPIC = new Topic<>(RunSettingsListener.class, Topic.BroadcastDirection.NONE);

    void runSettingsChanged();
}
