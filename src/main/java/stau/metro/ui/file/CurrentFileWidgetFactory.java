package stau.metro.ui.file;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.StatusBarWidget;
import com.intellij.openapi.wm.StatusBarWidgetFactory;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// The widget of the status bar with how many elements of the current file are beyond a threshold
/// ([CurrentFileWidget]). It can be switched off, as the others, in the context menu of the status bar.
public final class CurrentFileWidgetFactory implements StatusBarWidgetFactory {

    /// The id of the widget and of its factory, as in `plugin.xml`.
    static final @NonNls String ID = "StauMetro.CurrentFile";

    @Override
    public @NotNull @NonNls String getId() {
        return ID;
    }

    @Override
    public @NotNull @Nls String getDisplayName() {
        return MetroBundle.message("file.widget");
    }

    @Override
    public @NotNull StatusBarWidget createWidget(@NotNull Project project) {
        return new CurrentFileWidget(project);
    }
}
