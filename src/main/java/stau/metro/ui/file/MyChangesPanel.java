package stau.metro.ui.file;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.Task;
import com.intellij.openapi.project.Project;
import com.intellij.ui.ClientProperty;
import com.intellij.ui.components.ActionLink;
import com.intellij.util.ui.UIUtil;
import com.intellij.util.ui.accessibility.AccessibleAnnouncerUtil;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.ChangedText;
import stau.metro.changes.ChangesCheck;
import stau.metro.changes.ChangesReport;
import stau.metro.changes.LocalChangesProvider;
import stau.metro.changes.UnreadableChangeException;
import stau.metro.editor.FileMetricsListener;
import stau.metro.i18n.MetroBundle;
import stau.metro.i18n.NumberTexts;
import stau.metro.i18n.StauLocale;
import stau.metro.run.TimeStamp;
import stau.metro.thresholds.Severity;

import javax.swing.JComponent;
import javax.swing.JPanel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.event.ActionListener;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.stream.Stream;

/// The content of the tab My Changes: what the changes did to the metrics ([MyChangesView]), or that nothing got worse,
/// or why there is nothing to tell. It compares the changes of the working copy, or shows a comparison made by who
/// opened it, as the check of a commit. The one shown is made again when the thresholds or the accepted values change.
final class MyChangesPanel extends JPanel implements Disposable {

    private static final Logger LOG = Logger.getInstance(MyChangesPanel.class);

    private final Project project;
    private final ChangesHeader header = new ChangesHeader(this::checkWorkingCopy);
    private final TabMessage said = new TabMessage();
    private MyChangesView view;
    // that of the texts, which are written again when the language of the plugin changes
    private Locale language = StauLocale.current();
    // the changes compared last, to compare them again with other thresholds
    private @Nullable List<ChangedText> changes = null;
    private @Nullable ChangesReport report = null;
    private @Nullable @Nls String message = null;
    private @Nullable Comparison running = null;

    MyChangesPanel(@NotNull Project project) {
        super(new BorderLayout());
        this.project = project;
        view = new MyChangesView(project, this);
        add(header, BorderLayout.NORTH);
        // it stays for the next changes, and follows the theme of the IDE too while a message is in its place
        ClientProperty.put(this, UIUtil.NOT_IN_HIERARCHY_COMPONENTS,
                () -> Stream.<Component>of(said, view).filter(part -> part.getParent() == null).iterator());
        project.getMessageBus().connect(this).subscribe(FileMetricsListener.TOPIC, new FileMetricsListener() {
            @Override
            public void fileMetricsChanged() {
                final Supplier<List<ChangedText>> again = again();
                followLanguage();
                if (again != null) {
                    start(again);
                }
            }

            // the changes do not depend on what the editor shows
            @Override
            public void newCodeChanged() {
            }
        });
    }

    private void followLanguage() {
        if (language.equals(StauLocale.current())) {
            return;
        }
        language = StauLocale.current();
        header.label();
        view = new MyChangesView(project, this);
        if (changes != null && report != null) {
            show(changes, report);
        }
    }

    @Override
    public void doLayout() {
        header.fitWidth(getWidth());
        super.doLayout();
    }

    @Override
    public void dispose() {
        stop();
    }

    private void stop() {
        if (running != null) {
            running.cancel();
            running = null;
        }
    }

    /// Compares the changes of the working copy, and shows what they did.
    void checkWorkingCopy() {
        final LocalChangesProvider provider = available(project);
        if (provider == null) {
            stop();
            show(MetroBundle.message("changes.no-vcs"));
        } else {
            // the version control system tells the changes of what is saved
            FileDocumentManager.getInstance().saveAllDocuments();
            start(() -> provider.changes(project));
        }
    }

    /// Shows what some changes did.
    void show(@NotNull List<ChangedText> texts, @NotNull ChangesReport found) {
        stop();
        changes = texts;
        report = found;
        message = texts.isEmpty() ? MetroBundle.message("changes.none") : ChangesTexts.message(found);
        header.show(found.isWorse() ? ElementList.iconOf(worstOf(found)) : null,
                texts.isEmpty() ? "" : ChangesTexts.summary(found),
                MetroBundle.message("changes.compared", NumberTexts.formatCount(found.files()), found.files(),
                        new TimeStamp().toShortDisplayString()));
        if (message == null) {
            view.show(found);
        }
        fill(message == null);
        // the focus goes to a message, which is then read; to know what is in the elements, it has to be told
        if (message == null || !UIUtil.isFocusAncestor(this)) {
            announce(message == null ? header.getSummary() : message);
        }
    }

    private void announce(@Nls String text) {
        if (isShowing() && AccessibleAnnouncerUtil.isAnnouncingAvailable()) {
            AccessibleAnnouncerUtil.announce(this, text, false);
        }
    }

    private static Severity worstOf(ChangesReport found) {
        return found.elements().stream().map(ChangeList::severity).max(Severity::compareTo)
                .orElse(Severity.OK);
    }

    private void show(@Nls String said) {
        report = null;
        message = said;
        fill(false);
    }

    private void fill(boolean withElements) {
        TabFocus.keep(this, this::getPreferredFocus, () -> place(withElements));
    }

    // The header goes with a comparison; what is said takes the place of the elements
    private void place(boolean withElements) {
        header.setVisible(report != null && report.files() > 0);
        header.showOption(available(project) != null);
        if (!withElements) {
            said.show(Objects.requireNonNull(message), retry());
        }
        final JComponent content = withElements ? view : said;
        final Component shown = getComponentCount() > 1 ? getComponent(1) : null;
        // the view keeps the keyboard focus while it is only its elements that change
        if (shown != content) {
            if (shown != null) {
                remove(shown);
            }
            add(content, BorderLayout.CENTER);
        }
        revalidate();
        repaint();
    }

    // The link of the header, while the header is not there
    private @Nullable ActionLink retry() {
        return running != null || header.isVisible() || available(project) == null ? null
                : new ActionLink(MetroBundle.message("changes.again"), (ActionListener) event -> checkWorkingCopy());
    }

    // What to compare with the thresholds and the accepted values of now: what is being compared, as a part of it may
    // have been judged with those of before, or else what is shown; null if there is neither
    private @Nullable Supplier<List<ChangedText>> again() {
        if (running != null) {
            return running.source;
        }
        final List<ChangedText> known = changes;
        return known == null || report == null ? null : () -> known;
    }

    private void start(Supplier<List<ChangedText>> texts) {
        stop();
        running = new Comparison(texts);
        if (report == null) {
            show(MetroBundle.message("changes.checking"));
        }
        running.queue();
    }

    /// The support of the version control of the project, or `null` if it has none.
    static @Nullable LocalChangesProvider available(@NotNull Project project) {
        return LocalChangesProvider.EP_NAME.getExtensionList().stream()
                .filter(provider -> provider.isAvailable(project)).findFirst().orElse(null);
    }

    /// The comparison in the background, with its progress in the status bar.
    private final class Comparison extends Task.Backgroundable {

        private final Supplier<List<ChangedText>> source;
        private volatile @Nullable ProgressIndicator progress = null;
        private volatile boolean cancelled = false;
        private List<ChangedText> texts = List.of();
        private ChangesReport found;

        Comparison(Supplier<List<ChangedText>> source) {
            super(MyChangesPanel.this.project, MetroBundle.message("changes.progress"), true);
            this.source = source;
        }

        void cancel() {
            cancelled = true;
            final ProgressIndicator indicator = progress;
            if (indicator != null) {
                indicator.cancel();
            }
        }

        @Override
        public void run(@NotNull ProgressIndicator indicator) {
            progress = indicator;
            if (cancelled) {
                indicator.cancel();
            }
            indicator.checkCanceled();
            indicator.setIndeterminate(false);
            texts = source.get();
            found = ChangesCheck.of(MyChangesPanel.this.project, texts);
        }

        // whether it is still the one that the tab waits for
        private boolean ends() {
            final boolean mine = running == this;
            if (mine) {
                running = null;
            }
            return mine;
        }

        @Override
        public void onSuccess() {
            if (ends()) {
                show(texts, found);
            }
        }

        @Override
        public void onCancel() {
            if (ends() && report == null) {
                show(MetroBundle.message("changes.cancelled"));
            }
        }

        @Override
        public void onThrowable(@NotNull Throwable error) {
            if (error instanceof UnreadableChangeException unreadable) {
                LOG.info(error);
                if (ends()) {
                    show(MetroBundle.message("changes.unreadable", unreadable.getFile()));
                }
                return;
            }
            if (ends()) {
                show(MetroBundle.message("changes.failed"));
            }
            super.onThrowable(error);
        }
    }

    /// What gets the focus with the tab.
    @NotNull JComponent getPreferredFocus() {
        return getComponentCount() > 1 && getComponent(1) == view ? view.getPreferredFocus()
                : said.getPreferredFocus();
    }

    // ---------- for tests

    /// The elements shown, or `null` while there is a message in their place.
    @Nullable MyChangesView getView() {
        return getComponentCount() > 1 && getComponent(1) == view ? view : null;
    }

    /// What is said in place of the elements, or `null` while there are some.
    @Nullable String getMessage() {
        return message;
    }

    @NotNull ChangesHeader getHeader() {
        return header;
    }

    /// Whether a comparison is on its way.
    boolean isComparing() {
        return running != null;
    }
}
