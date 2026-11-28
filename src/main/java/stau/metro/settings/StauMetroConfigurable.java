package stau.metro.settings;

import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.PluginLanguage;

import javax.swing.*;

/**
 * Settings | Tools | Stau Metro.
 */
public final class StauMetroConfigurable implements SearchableConfigurable {

    private @Nullable ComboBox<PluginLanguage> languageCombo;

    @Override
    public @NotNull @NonNls String getId() {
        return "stau.metro.settings";
    }

    @Override
    public @Nls String getDisplayName() {
        return "Stau Metro";
    }

    @Override
    public @NotNull JComponent createComponent() {
        languageCombo = new ComboBox<>(PluginLanguage.values());
        // Both SimpleListCellRenderer.create variants are deprecated in recent IDE versions
        languageCombo.setRenderer(new SimpleListCellRenderer<PluginLanguage>() {
            @Override
            public void customize(@NotNull JList<? extends PluginLanguage> list, PluginLanguage language, int index,
                                  boolean selected, boolean hasFocus) {
                setText(language == null ? "" : label(language));
            }
        });
        return FormBuilder.createFormBuilder()
                .addLabeledComponent(MetroBundle.message("settings.language"), languageCombo)
                .addComponentToRightColumn(new JBLabel(MetroBundle.message("settings.language.note"),
                        UIUtil.ComponentStyle.SMALL, UIUtil.FontColor.BRIGHTER))
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
    }

    private static @Nls String label(PluginLanguage language) {
        return switch (language) {
            case AUTO -> MetroBundle.message("settings.language.auto");
            case EN -> MetroBundle.message("settings.language.en");
            case ES -> MetroBundle.message("settings.language.es");
        };
    }

    @Override
    public boolean isModified() {
        return languageCombo != null && languageCombo.getItem() != StauMetroConfig.getInstance().getLanguage();
    }

    @Override
    public void apply() {
        if (languageCombo == null) {
            return;
        }
        StauMetroConfig.getInstance().setLanguage(languageCombo.getItem());
    }

    @Override
    public void reset() {
        if (languageCombo != null) {
            languageCombo.setItem(StauMetroConfig.getInstance().getLanguage());
        }
    }

    @Override
    public void disposeUIResources() {
        languageCombo = null;
    }

    @TestOnly
    void selectLanguage(@NotNull PluginLanguage language) {
        if (languageCombo != null) {
            languageCombo.setItem(language);
        }
    }
}
