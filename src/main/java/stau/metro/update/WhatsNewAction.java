package stau.metro.update;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.help.HelpManager;
import com.intellij.openapi.project.DumbAwareAction;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.UserHelp;

/// What's New in Stau Metro: opens the release notes, as the notice of an update does ([UpdateNotice]), which is shown
/// only once. In the menu of the tool window; elsewhere it is found by its name.
public final class WhatsNewAction extends DumbAwareAction {

    /// The id of the action in `plugin.xml`.
    public static final @NonNls String ID = "StauMetro.WhatsNew";

    public WhatsNewAction() {
        super(MetroBundle.messagePointer("action.StauMetro.WhatsNew.text"),
                MetroBundle.messagePointer("action.StauMetro.WhatsNew.description"));
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    // The text and the description follow the language of the plugin, not the one of the IDE
    @Override
    public void update(@NotNull AnActionEvent event) {
        event.getPresentation().setText(MetroBundle.message("action.StauMetro.WhatsNew.text"));
        event.getPresentation().setDescription(MetroBundle.message("action.StauMetro.WhatsNew.description"));
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent event) {
        HelpManager.getInstance().invokeHelp(UserHelp.RELEASE_NOTES);
    }
}
