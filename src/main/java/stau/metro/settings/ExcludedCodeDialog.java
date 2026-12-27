package stau.metro.settings;

import com.intellij.openapi.fileChooser.FileChooser;
import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;

import javax.swing.*;
import java.awt.*;

/// Asks for an entry of the list of code that the project excludes from the metrics ([ExcludedCode]): a path chosen in
/// the file chooser or written, with `*` and `**` if wanted. It does not accept a text that is not a path of the list,
/// and says why.
final class ExcludedCodeDialog extends DialogWrapper {

    private static final int COLUMNS = 45;

    private final Project project;
    private final TextFieldWithBrowseButton field = new TextFieldWithBrowseButton();

    /// @param entry the entry to edit, `null` for a new one
    ExcludedCodeDialog(@NotNull Project project, @NotNull Component parent, @Nullable String entry) {
        super(parent, false);
        this.project = project;
        setTitle(MetroBundle.message(entry == null ? "settings.excluded.add.title" : "settings.excluded.edit.title"));
        field.setText(entry == null ? "" : entry);
        field.getTextField().setColumns(COLUMNS);
        field.addActionListener(event -> choose());
        initValidation();
        init();
    }

    @Override
    protected @NotNull JComponent createCenterPanel() {
        return FormBuilder.createFormBuilder()
                .addLabeledComponent(MetroBundle.message("settings.excluded.path"), field)
                .addComponentToRightColumn(StauMetroConfigurable.note("settings.excluded.path.note"))
                .getPanel();
    }

    @Override
    public @NotNull JComponent getPreferredFocusedComponent() {
        return field.getTextField();
    }

    // Windows copies paths with \, which is no part of a name there; elsewhere hardly ever
    @NotNull String entry() {
        return PathPattern.normalize(field.getText().replace('\\', '/'));
    }

    // For tests
    void setEntry(@NotNull String text) {
        field.setText(text);
    }

    // An empty field only has OK off: it opens so, and needs no error
    @Override
    protected @Nullable ValidationInfo doValidate() {
        if (entry().isEmpty()) {
            return new ValidationInfo("");
        }
        final String problem = ExcludedCode.problemOf(entry());
        return problem == null ? null : new ValidationInfo(problem, field.getTextField());
    }

    private void choose() {
        final FileChooserDescriptor descriptor = new FileChooserDescriptor(true, true, false, false, false, false)
                .withTitle(MetroBundle.message("settings.excluded.choose"));
        final VirtualFile chosen = FileChooser.chooseFile(descriptor, field, project, directory());
        if (chosen != null) {
            final String path = ExcludedCode.entryFor(project, chosen);
            // the project directory and those above it have none: the field then says why it is not accepted
            field.setText(path == null ? "." : path);
        }
    }

    private @Nullable VirtualFile directory() {
        final String base = project.getBasePath();
        if (base == null) {
            return null;
        }
        final LocalFileSystem files = LocalFileSystem.getInstance();
        final VirtualFile written = field.getText().isBlank() ? null : files.findFileByPath(base + "/" + entry());
        return written != null ? written : files.findFileByPath(base);
    }
}
