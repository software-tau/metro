package stau.metro.settings;

import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ConfigurableEP;
import com.intellij.openapi.project.ProjectManager;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// The name of the Settings | Tools | Stau Metro | Project node as the Settings tree shows it. The page is registered
/// in `plugin.xml` with a bundle and a `key`, so the platform resolves its name in the language of the IDE, not in the
/// one of the plugin ([ConfigurableEP#getDisplayName]); asking the registered extension gives the same text as the
/// tree, whatever the two languages are.
public final class ProjectPageName {

    // The id of the page in plugin.xml
    static final String PAGE_ID = "stau.metro.settings.project";

    private ProjectPageName() {
    }

    public static @NotNull @Nls String get() {
        for (final ConfigurableEP<Configurable> page
                : Configurable.PROJECT_CONFIGURABLE.getExtensions(ProjectManager.getInstance().getDefaultProject())) {
            if (PAGE_ID.equals(page.id)) {
                return page.getDisplayName();
            }
        }
        // The page is not registered (it always is in the IDE): the name in the language of the plugin
        return MetroBundle.message("settings.project.page");
    }
}
