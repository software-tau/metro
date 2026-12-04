package stau.metro.settings;

import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.ui.JBIntSpinner;
import com.intellij.ui.SimpleListCellRenderer;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import com.intellij.util.ui.UIUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.editor.EditorRefresh;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.PluginLanguage;

import javax.swing.*;

/**
 * Settings | Tools | Stau Metro.
 */
public final class StauMetroConfigurable implements SearchableConfigurable {

    private @Nullable ComboBox<PluginLanguage> languageCombo;
    private @Nullable JBCheckBox includeGeneratedCodeBox;
    private @Nullable JBCheckBox saveHistoryBox;
    private @Nullable JBIntSpinner historyLimitSpinner;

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
        includeGeneratedCodeBox = new JBCheckBox(MetroBundle.message("settings.include.generated.code"));
        saveHistoryBox = new JBCheckBox(MetroBundle.message("settings.history.save"));
        historyLimitSpinner = new JBIntSpinner(StauMetroConfig.DEFAULT_HISTORY_LIMIT,
                StauMetroConfig.MIN_HISTORY_LIMIT, StauMetroConfig.MAX_HISTORY_LIMIT);
        final JBIntSpinner limit = historyLimitSpinner;
        saveHistoryBox.addItemListener(event -> limit.setEnabled(((JBCheckBox) event.getItem()).isSelected()));
        return FormBuilder.createFormBuilder()
                .addLabeledComponent(MetroBundle.message("settings.language"), languageCombo)
                .addComponentToRightColumn(new JBLabel(MetroBundle.message("settings.language.note"),
                        UIUtil.ComponentStyle.SMALL, UIUtil.FontColor.BRIGHTER))
                .addComponent(includeGeneratedCodeBox)
                .addComponent(new JBLabel(MetroBundle.message("settings.include.generated.code.note"),
                        UIUtil.ComponentStyle.SMALL, UIUtil.FontColor.BRIGHTER))
                .addComponent(saveHistoryBox)
                .addLabeledComponent(MetroBundle.message("settings.history.limit"), historyLimitSpinner)
                .addComponent(new JBLabel(MetroBundle.message("settings.history.note"),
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
        final StauMetroConfig config = StauMetroConfig.getInstance();
        return (languageCombo != null && languageCombo.getItem() != config.getLanguage())
                || (includeGeneratedCodeBox != null
                && includeGeneratedCodeBox.isSelected() != config.isIncludeGeneratedCode())
                || (saveHistoryBox != null && saveHistoryBox.isSelected() != config.isSaveHistory())
                || (historyLimitSpinner != null && historyLimitSpinner.getNumber() != config.getHistoryLimit());
    }

    @Override
    public void apply() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        if (includeGeneratedCodeBox != null) {
            config.setIncludeGeneratedCode(includeGeneratedCodeBox.isSelected());
        }
        if (saveHistoryBox != null) {
            config.setSaveHistory(saveHistoryBox.isSelected());
        }
        if (historyLimitSpinner != null) {
            config.setHistoryLimit(historyLimitSpinner.getNumber());
        }
        if (languageCombo != null) {
            final boolean changed = languageCombo.getItem() != config.getLanguage();
            config.setLanguage(languageCombo.getItem());
            if (changed) {
                // the hints and the problems in the editor are texts of the plugin
                EditorRefresh.restartHighlighting();
            }
        }
    }

    @Override
    public void reset() {
        final StauMetroConfig config = StauMetroConfig.getInstance();
        if (languageCombo != null) {
            languageCombo.setItem(config.getLanguage());
        }
        if (includeGeneratedCodeBox != null) {
            includeGeneratedCodeBox.setSelected(config.isIncludeGeneratedCode());
        }
        if (saveHistoryBox != null) {
            saveHistoryBox.setSelected(config.isSaveHistory());
        }
        if (historyLimitSpinner != null) {
            historyLimitSpinner.setNumber(config.getHistoryLimit());
            historyLimitSpinner.setEnabled(config.isSaveHistory());
        }
    }

    @Override
    public void disposeUIResources() {
        languageCombo = null;
        includeGeneratedCodeBox = null;
        saveHistoryBox = null;
        historyLimitSpinner = null;
    }

    @TestOnly
    void selectLanguage(@NotNull PluginLanguage language) {
        if (languageCombo != null) {
            languageCombo.setItem(language);
        }
    }
}
