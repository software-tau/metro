package stau.metro.editor;

import com.intellij.util.messages.Topic;

/// Told, on the message bus of a project and in the EDT, that what the editor shows of the files may have changed
/// without an edit: another profile or other thresholds, the accepted values, the measurement options, the language of
/// the plugin... Whoever shows [FileMetrics] reads them again then, as the hints and the inspection do
/// ([EditorRefresh]).
public interface FileMetricsListener {

    @Topic.ProjectLevel
    Topic<FileMetricsListener> TOPIC = new Topic<>(FileMetricsListener.class, Topic.BroadcastDirection.NONE);

    void fileMetricsChanged();

    /// Other code of the files is new, with the option Only New Code ([stau.metro.newcode.NewCode]): their values are the
    /// same, but the editor shows those of other elements.
    default void newCodeChanged() {
        fileMetricsChanged();
    }
}
