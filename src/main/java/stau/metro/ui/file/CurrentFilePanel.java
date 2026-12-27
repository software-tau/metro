package stau.metro.ui.file;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Disposer;
import com.intellij.ui.ClientProperty;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.update.Activatable;
import com.intellij.util.ui.update.UiNotifyConnector;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.StauLocale;
import stau.metro.settings.StauMetroConfig;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.util.Locale;
import java.util.stream.Stream;

/// The content of the tab Current File: the values of the file of the selected editor ([FileView]), or why it has none
/// ([FileMessage]). It follows the file only while it is on screen ([LiveFile]).
final class CurrentFilePanel extends JPanel implements Activatable, LiveFile.Follower, Disposable {

    private final Project project;
    private final FileMessage message;
    private FileView view;
    // that of the texts of the view, which is made again when the language of the plugin changes
    private Locale language = StauLocale.current();

    CurrentFilePanel(@NotNull Project project) {
        super(new BorderLayout());
        this.project = project;
        message = new FileMessage(project);
        view = newView();
        // a change of theme reaches also the one of them that waits for its turn
        ClientProperty.put(this, UIUtil.NOT_IN_HIERARCHY_COMPONENTS,
                () -> Stream.<Component>of(message, view).filter(part -> part.getParent() == null).iterator());
        Disposer.register(this, UiNotifyConnector.installOn(this, this));
    }

    private FileView newView() {
        return new FileView(project, () -> LiveFile.getInstance(project).refresh());
    }

    @Override
    public void showNotify() {
        LiveFile.getInstance(project).follow(this);
    }

    @Override
    public void hideNotify() {
        if (!project.isDisposed()) {
            LiveFile.getInstance(project).leave(this);
        }
    }

    @Override
    public void dispose() {
        hideNotify();
    }

    @Override
    public void fileChanged(@NotNull FileState state) {
        if (!language.equals(StauLocale.current())) {
            language = StauLocale.current();
            view = newView();
        }
        TabFocus.keep(this, this::getPreferredFocus, () -> show(state));
    }

    private void show(FileState state) {
        if (FileTexts.message(state) != null) {
            message.show(state);
            put(message);
        } else {
            view.show(state, LiveFile.getInstance(project).caretIn(state));
            put(view);
        }
    }

    private void put(JComponent shown) {
        if (getComponentCount() == 0 || getComponent(0) != shown) {
            removeAll();
            add(shown, BorderLayout.CENTER);
            revalidate();
            repaint();
        }
    }

    @Override
    public void caretMoved(int offset) {
        view.followCaret(offset);
    }

    @Override
    public boolean wantsEveryMetric() {
        return StauMetroConfig.getInstance().isCurrentFileEveryMetric();
    }

    /// What gets the focus with the tab.
    @NotNull JComponent getPreferredFocus() {
        return getComponentCount() > 0 && getComponent(0) == view ? view.getPreferredFocus()
                : message.getPreferredFocus();
    }

    /// The values shown, or `null` while there is a message in their place.
    @Nullable FileView getView() {
        return getComponentCount() > 0 && getComponent(0) == view ? view : null;
    }

    /// What is said in place of the values, or `null` while there are some.
    @Nullable String getMessage() {
        return getComponentCount() > 0 && getComponent(0) == message ? message.getText() : null;
    }
}
