package stau.metro.settings;

import com.intellij.ide.DataManager;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.options.ex.Settings;
import com.intellij.ui.components.ActionLink;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.event.ActionListener;
import java.awt.event.HierarchyEvent;
import java.util.function.Consumer;

/// A link to another page of the settings dialog that shows it. It is hidden where the dialog does not have that page,
/// as the settings for new projects, which leave out some pages of a project.
final class SettingsPageLink extends ActionLink {

    private final String pageId;
    private final Consumer<Configurable> opened;

    /// @param pageId the id the page is registered with
    SettingsPageLink(@NotNull @Nls String text, @NotNull @NonNls String pageId) {
        this(text, pageId, page -> {
        });
    }

    /// @param opened what to do with the page once it is shown, as going to the place of it that the text names
    SettingsPageLink(@NotNull @Nls String text, @NotNull @NonNls String pageId,
                     @NotNull Consumer<Configurable> opened) {
        super(text, (ActionListener) event -> ((SettingsPageLink) event.getSource()).open());
        this.pageId = pageId;
        this.opened = opened;
        addHierarchyListener(event -> {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                hideWithoutPage();
            }
        });
    }

    @NotNull @NonNls String pageId() {
        return pageId;
    }

    // Outside the settings dialog there is nothing to look in
    void hideWithoutPage() {
        final Settings settings = settings();
        if (settings != null) {
            setVisible(settings.find(pageId) != null);
        }
    }

    private void open() {
        final Settings settings = settings();
        final Configurable page = settings == null ? null : settings.find(pageId);
        if (page != null) {
            settings.select(page).doWhenDone(() -> opened.accept(page));
        }
    }

    private @Nullable Settings settings() {
        return Settings.KEY.getData(DataManager.getInstance().getDataContext(this));
    }
}
