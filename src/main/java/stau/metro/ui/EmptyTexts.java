package stau.metro.ui;

import com.intellij.util.ui.ComponentWithEmptyText;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.MetroBundle;

/// What a table or a tree of the plugin says while it has no rows. The default text of the platform, "Nothing to
/// show", follows the language of the IDE, not the one of the plugin (MTR-111).
public final class EmptyTexts {

    private EmptyTexts() {
    }

    public static void install(@NotNull ComponentWithEmptyText component) {
        component.getEmptyText().setText(MetroBundle.message("ui.table.empty"));
    }
}
