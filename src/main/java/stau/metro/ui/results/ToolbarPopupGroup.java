package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.actionSystem.ex.ActionUtil;
import com.intellij.openapi.actionSystem.ex.TooltipDescriptionProvider;
import com.intellij.openapi.project.DumbAware;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.i18n.MetroBundle;

import javax.swing.Icon;

/// A button of the toolbar of the results that opens several related actions. The toolbar has a button for what is used
/// at every run, and groups the rest, so that all of it fits at the usual height of the tool window: what does not fit
/// goes behind a chevron, where nobody looks for it.
abstract class ToolbarPopupGroup extends DefaultActionGroup implements DumbAware, TooltipDescriptionProvider {

    private final @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String text;
    private final @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String hint;

    ToolbarPopupGroup(@NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String text,
                      @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String hint, @NotNull Icon icon) {
        this.text = text;
        this.hint = hint;
        setPopup(true);
        getTemplatePresentation().setText(MetroBundle.messagePointer(text));
        getTemplatePresentation().setDescription(MetroBundle.messagePointer(hint));
        getTemplatePresentation().setIcon(icon);
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setText(MetroBundle.message(text));
        event.getPresentation().setDescription(MetroBundle.message(hint));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.EDT;
    }

    /// Gives an action what it does or, when it is disabled, why: the description, which its button in a toolbar shows
    /// as its tooltip, and the property that the items of a popup show instead.
    static void describe(@NotNull Presentation presentation, @NotNull @Nls String description) {
        presentation.setDescription(description);
        presentation.putClientProperty(ActionUtil.TOOLTIP_TEXT, description);
    }
}
