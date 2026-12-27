package stau.metro.settings;

import com.intellij.util.messages.Topic;

/// Told, on the message bus of a project, that the measurement settings it shares, or its list of code that is not
/// measured, changed ([ProjectRunSettings]): in the settings, by an action, or because the file changed on disk. In any
/// thread.
public interface RunSettingsListener {

    @Topic.ProjectLevel
    Topic<RunSettingsListener> TOPIC = new Topic<>(RunSettingsListener.class, Topic.BroadcastDirection.NONE);

    void runSettingsChanged();
}
