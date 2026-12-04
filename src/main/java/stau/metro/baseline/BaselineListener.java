package stau.metro.baseline;

import com.intellij.util.messages.Topic;

/// Told, on the message bus of a project, that its acceptances changed: accepted or removed in the IDE, a baseline
/// created, or the file changed on disk. In the EDT.
public interface BaselineListener {

    @Topic.ProjectLevel
    Topic<BaselineListener> TOPIC = new Topic<>(BaselineListener.class, Topic.BroadcastDirection.NONE);

    void baselineChanged();
}
