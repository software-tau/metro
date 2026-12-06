package stau.metro.ui.results;

import com.intellij.util.messages.Topic;
import org.jetbrains.annotations.NotNull;
import stau.metro.settings.MetricTableSpecification;

/// Told, on the message bus of the application, that a results table changed the saved layout of its level: the
/// columns it hides, their order or their widths, or all of it at once with Reset Layout. Every view of the same
/// profile shares that layout, so the tables of the other views that show it take it again. In the EDT.
public interface TableLayoutListener {

    @Topic.AppLevel
    Topic<TableLayoutListener> TOPIC = new Topic<>(TableLayoutListener.class, Topic.BroadcastDirection.NONE);

    /// @param layout the layout that changed
    /// @param source the model of the table that changed it, which already shows it
    void layoutChanged(@NotNull MetricTableSpecification layout, @NotNull Object source);
}
