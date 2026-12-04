package stau.metro.ui.scope;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.openapi.util.text.TextWithMnemonic;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.util.ui.JBUI;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.scope.ChangedFilesProvider;
import stau.metro.scope.ChangedFilesScope;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/// The "Only files changed since" row of the scope dialog of Calculate Metrics: a check box and an editable list of
/// branches (a commit can be typed). It limits the scope chosen above it to the files changed since the reference.
/// It exists only for a project a [ChangedFilesProvider] serves, so without the Git plugin, or in a project that does
/// not use Git, the dialog has no such row.
public final class ChangedFilesChoice {

    private final JBCheckBox enabled = new JBCheckBox();
    private final ComboBox<String> references;
    private final JPanel panel = new JPanel(new BorderLayout(JBUI.scale(8), 0));

    private ChangedFilesChoice(@NotNull List<String> suggestions) {
        final TextWithMnemonic text = TextWithMnemonic.parse(MetroBundle.message("ui.scope.changed-files"));
        enabled.setText(text.getText());
        if (text.hasMnemonic()) {
            enabled.setMnemonic(text.getMnemonicChar());
            enabled.setDisplayedMnemonicIndex(text.getMnemonicIndex());
        }
        references = new ComboBox<>(suggestions.toArray(String[]::new));
        references.setEditable(true);
        references.setEnabled(false);
        references.getAccessibleContext().setAccessibleName(MetroBundle.message("ui.scope.changed-files.accessible"));
        // the reference is for the check box selected
        enabled.addItemListener(event -> references.setEnabled(enabled.isSelected()));
        panel.add(enabled, BorderLayout.WEST);
        panel.add(references, BorderLayout.CENTER);
    }

    /// The row for the project, or `null` when it does not use a version control system with a provider.
    public static @Nullable ChangedFilesChoice create(@NotNull Project project) {
        final ChangedFilesProvider provider = ChangedFilesScope.providerFor(project);
        return provider == null ? null : new ChangedFilesChoice(provider.suggestedReferences(project));
    }

    public @NotNull JComponent getComponent() {
        return panel;
    }

    public boolean isSelected() {
        return enabled.isSelected();
    }

    public void setSelected(boolean selected) {
        enabled.setSelected(selected);
    }

    /// The branch or commit the user chose or typed, without the spaces around it.
    public @NotNull String getReference() {
        return String.valueOf(references.getEditor().getItem()).trim();
    }

    public void setReference(@NotNull String reference) {
        references.getEditor().setItem(reference);
    }

    /// The references the list offers, the default one first.
    public @NotNull List<String> getSuggestions() {
        final List<String> suggestions = new ArrayList<>();
        for (int i = 0; i < references.getItemCount(); i++) {
            suggestions.add(references.getItemAt(i));
        }
        return suggestions;
    }

    public boolean isReferenceEnabled() {
        return references.isEnabled();
    }
}
