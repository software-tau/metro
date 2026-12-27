package stau.metro.ui.file;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.event.CaretEvent;
import com.intellij.openapi.editor.event.CaretListener;
import com.intellij.openapi.editor.event.DocumentEvent;
import com.intellij.openapi.editor.event.DocumentListener;
import com.intellij.openapi.editor.event.EditorEventMulticaster;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.fileEditor.FileEditor;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.fileEditor.FileEditorManagerEvent;
import com.intellij.openapi.fileEditor.FileEditorManagerListener;
import com.intellij.openapi.project.DumbService;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.roots.ModuleRootEvent;
import com.intellij.openapi.roots.ModuleRootListener;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiCompiledElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.SingleRootFileViewProvider;
import com.intellij.util.Alarm;
import com.intellij.util.concurrency.AppExecutorUtil;
import com.intellij.util.messages.MessageBusConnection;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.concurrency.CancellablePromise;
import stau.metro.baseline.ProjectBaseline;
import stau.metro.core.LanguageSupport;
import stau.metro.editor.FileMetrics;
import stau.metro.editor.FileMetricsListener;
import stau.metro.newcode.NewCode;
import stau.metro.run.TraversedFiles;
import stau.metro.settings.ExcludedCode;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/// The values of the file of the selected editor of a project, kept up to date while somebody follows them: the tab
/// Current File while it is on screen, and the widget of the status bar. They share one computation, and that one shares
/// its values with the hints and the inspection ([FileMetrics]). While nobody follows, it listens to nothing.
///
/// The values are read in the background a moment after the last edit, and at once when another editor is selected. Until
/// the new ones are ready the followers keep what they have, so nothing flickers; only when they take long for another
/// file, or while the IDE indexes, are the followers told that they are on their way.
///
/// For the EDT, except where the listeners of the platform come from another thread.
@Service(Service.Level.PROJECT)
final class LiveFile implements Disposable {

    /// How long the code has to rest before it is measured again.
    private static final int REST = 300;
    /// How long the values of another file may take before the followers are told to wait.
    private static final int PATIENCE = 400;

    /// Whoever shows the values. Called in the EDT.
    interface Follower {

        void fileChanged(@NotNull FileState state);

        /// The caret of the editor moved to another offset of the file that was shown last, which has not changed since.
        default void caretMoved(int offset) {
        }

        /// Whether it shows the metrics without thresholds too.
        default boolean wantsEveryMetric() {
            return false;
        }
    }

    private final Project project;
    private final Set<Follower> followers = new LinkedHashSet<>();
    private final Alarm rest = new Alarm(this);
    private final Alarm patience = new Alarm(this);
    // lives while there are followers
    private @Nullable Disposable watch = null;
    private @Nullable FileState state = null;
    // the values on their way, of the file that was selected when they were asked for
    private @Nullable CancellablePromise<FileState> reading = null;
    // the file whose edits count, and whether it may have changed since the values were read; the edits may come from
    // another thread
    private volatile @Nullable VirtualFile selected = null;
    private volatile boolean outdated = false;

    LiveFile(@NotNull Project project) {
        this.project = project;
    }

    static @NotNull LiveFile getInstance(@NotNull Project project) {
        return project.getService(LiveFile.class);
    }

    @Override
    public void dispose() {
        followers.clear();
        state = null;
        selected = null;
    }

    /// Starts to tell the follower, with what is known now if there is something.
    void follow(@NotNull Follower follower) {
        if (!followers.add(follower)) {
            return;
        }
        if (watch == null) {
            watch = Disposer.newDisposable(this, "Stau Metro current file");
            listen(watch);
        }
        if (state != null) {
            follower.fileChanged(state);
        }
        if (state == null || follower.wantsEveryMetric()) {
            readSoon(0);
        }
    }

    /// Stops telling the follower. After the last one nothing is kept, nor computed.
    void leave(@NotNull Follower follower) {
        if (!followers.remove(follower) || !followers.isEmpty() || watch == null) {
            return;
        }
        rest.cancelAllRequests();
        patience.cancelAllRequests();
        stopReading();
        Disposer.dispose(watch);
        watch = null;
        state = null;
        selected = null;
    }

    /// Reads the values again, because a follower wants others.
    void refresh() {
        if (watch != null) {
            readSoon(0);
        }
    }

    /// Where the caret is in the editor of the file of the state; -1 if another one is selected.
    int caretIn(@NotNull FileState shown) {
        final Editor editor = FileEditorManager.getInstance(project).getSelectedTextEditor();
        return editor != null && shown.file() != null
                && shown.file().equals(FileDocumentManager.getInstance().getFile(editor.getDocument()))
                ? editor.getCaretModel().getOffset() : -1;
    }

    // ---------- when to read

    private void listen(Disposable parent) {
        final MessageBusConnection bus = project.getMessageBus().connect(parent);
        bus.subscribe(FileEditorManagerListener.FILE_EDITOR_MANAGER, new FileEditorManagerListener() {
            @Override
            public void selectionChanged(@NotNull FileEditorManagerEvent event) {
                readSoon(0);
            }
        });
        bus.subscribe(DumbService.DUMB_MODE, new DumbService.DumbModeListener() {
            @Override
            public void exitDumbMode() {
                readSoon(0);
            }
        });
        bus.subscribe(ModuleRootListener.TOPIC, new ModuleRootListener() {
            @Override
            public void rootsChanged(@NotNull ModuleRootEvent event) {
                readSoon(REST);
            }
        });
        bus.subscribe(FileMetricsListener.TOPIC, () -> readSoon(0));
        final EditorEventMulticaster editors = EditorFactory.getInstance().getEventMulticaster();
        editors.addDocumentListener(new DocumentListener() {
            @Override
            public void documentChanged(@NotNull DocumentEvent event) {
                final VirtualFile file = selected;
                if (file != null && file.equals(FileDocumentManager.getInstance().getFile(event.getDocument()))) {
                    readSoon(REST);
                }
            }
        }, parent);
        editors.addCaretListener(new CaretListener() {
            @Override
            public void caretPositionChanged(@NotNull CaretEvent event) {
                caretMoved(event);
            }
        }, parent);
    }

    // From any thread
    private void readSoon(int delay) {
        outdated = true;
        rest.cancelAllRequests();
        rest.addRequest(this::read, delay);
    }

    private void caretMoved(CaretEvent event) {
        final Editor editor = event.getEditor();
        // after an edit the offsets are those of another code: the caret is looked up again with the new values
        if (outdated || state == null || editor.getProject() != project
                || editor != FileEditorManager.getInstance(project).getSelectedTextEditor()) {
            return;
        }
        final int offset = caretIn(state);
        if (offset >= 0) {
            List.copyOf(followers).forEach(follower -> follower.caretMoved(offset));
        }
    }

    // ---------- reading

    private void read() {
        final Disposable lifetime = watch;
        if (lifetime == null || project.isDisposed()) {
            return;
        }
        final VirtualFile file = selectedFile();
        selected = file;
        patience.cancelAllRequests();
        // they may be of a file that is no longer selected
        stopReading();
        if (file == null) {
            show(FileState.NO_EDITOR);
            return;
        }
        patience.addRequest(() -> tellToWait(file), PATIENCE);
        if (ProjectBaseline.isAvailable(project) && !ProjectBaseline.isRead(project)) {
            // the first who asks for the accepted values reads their file, and that is not for a read action
            ApplicationManager.getApplication().executeOnPooledThread(() -> {
                if (!project.isDisposed()) {
                    ProjectBaseline.acceptancesOf(project);
                    readSoon(0);
                }
            });
            return;
        }
        final boolean everyMetric = followers.stream().anyMatch(Follower::wantsEveryMetric);
        reading = ReadAction.nonBlocking(() -> stateOf(project, file, everyMetric))
                .inSmartMode(project)
                .withDocumentsCommitted(project)
                .coalesceBy(this)
                .expireWith(lifetime)
                .finishOnUiThread(ModalityState.nonModal(), read -> {
                    // while the version to compare with is read, what is shown stays: the listener says when it is there
                    if (read != null && file.equals(selected)) {
                        patience.cancelAllRequests();
                        show(read);
                    }
                })
                .submit(AppExecutorUtil.getAppExecutorService());
    }

    private void stopReading() {
        if (reading != null) {
            reading.cancel();
            reading = null;
        }
    }

    private @Nullable VirtualFile selectedFile() {
        final FileEditor editor = FileEditorManager.getInstance(project).getSelectedEditor();
        return editor == null ? null : editor.getFile();
    }

    // The values of the file shown stay while they are read again, unless the indexes keep them waiting
    private void tellToWait(VirtualFile file) {
        final boolean indexing = DumbService.isDumb(project);
        if (indexing || state == null || !Objects.equals(state.file(), file)) {
            tell(FileState.isSourceName(file)
                    ? FileState.of(indexing ? FileState.Kind.INDEXING : FileState.Kind.MEASURING, file)
                    : FileState.of(FileState.Kind.OTHER_LANGUAGE, file));
        }
    }

    private void show(FileState read) {
        // an edit made meanwhile has asked for another reading already
        outdated = !rest.isEmpty();
        tell(read);
    }

    private void tell(FileState told) {
        state = told;
        List.copyOf(followers).forEach(follower -> follower.fileChanged(told));
    }

    // In a background thread, inside a read action; null if it is not known yet which code of the file is new
    private static @Nullable FileState stateOf(Project project, VirtualFile file, boolean everyMetric) {
        final PsiFile psi = file.isValid() ? PsiManager.getInstance(project).findFile(file) : null;
        if (psi == null || !FileMetrics.measures(psi)) {
            return FileState.of(kindOf(project, file, psi), file);
        }
        final NewCode.InFile newCode = NewCode.isOn() ? NewCode.getInstance(project).of(psi) : null;
        if (newCode != null && newCode.state() == NewCode.State.PENDING) {
            return null;
        }
        final FileMetrics metrics = FileMetrics.of(psi, everyMetric);
        final boolean inRuns = TraversedFiles.isTraversable(psi);
        return newCode == null ? FileState.measured(file, metrics, inRuns)
                : FileState.onlyNew(file, metrics, inRuns, newCode);
    }

    // Why the editor does not measure the file
    private static FileState.Kind kindOf(Project project, VirtualFile file, @Nullable PsiFile psi) {
        if (psi instanceof PsiCompiledElement || "class".equals(file.getExtension())) {
            return FileState.Kind.COMPILED;
        }
        if (!FileState.isSourceName(file)) {
            return FileState.Kind.OTHER_LANGUAGE;
        }
        if (SingleRootFileViewProvider.isTooLargeForIntelligence(file)) {
            return FileState.Kind.TOO_LARGE;
        }
        if (FileState.isKotlinName(file) && LanguageSupport.EXTENSION_POINT_NAME.getExtensionList().isEmpty()) {
            return FileState.Kind.KOTLIN_DISABLED;
        }
        return ExcludedCode.contains(project, file) ? FileState.Kind.EXCLUDED : FileState.Kind.LEFT_OUT;
    }
}
