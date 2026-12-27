package stau.metro.newcode;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileEditor.FileEditorManager;
import com.intellij.openapi.progress.ProcessCanceledException;
import com.intellij.openapi.progress.ProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.progress.util.ProgressIndicatorBase;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.Key;
import com.intellij.openapi.util.Ref;
import com.intellij.openapi.util.TextRange;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.testFramework.LightVirtualFile;
import com.intellij.util.Alarm;
import com.intellij.util.concurrency.AppExecutorUtil;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.changes.UnreadableChangeException;
import stau.metro.editor.EditorRefresh;
import stau.metro.settings.StauMetroConfig;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;

/// Which code of the open files is new, for the editor to show only the metrics of that one while the option Only New
/// Code is on: since the main branch in a Git project, or else since the last commit ([BaseVersionProvider]). An
/// element is new when a line of it is, or when some were deleted from the middle of it.
///
/// The version that a file is compared with is read in the background, once, and kept until there is another one: to look
/// at the code while it is edited costs only comparing the lines, once for each version of the file. Until it is read no
/// element is new, and then the open files are highlighted again: the hints of the code that is not new do not come and
/// go. A file that nothing can be told of, as one out of version control, is shown whole.
///
/// Only what the editor shows asks here. Inspect Code, the results and the CI command look at all the code.
@Service(Service.Level.PROJECT)
public final class NewCode implements Disposable {

    private static final Logger LOG = Logger.getInstance(NewCode.class);
    private static final Key<Compared> COMPARED = Key.create("stau.metro.new-code");
    // How long to wait for more changes of the version control system before asking it again
    private static final int REST_MS = 300;

    private final Project project;
    private final Map<VirtualFile, Base> bases = new ConcurrentHashMap<>();
    private final Set<VirtualFile> reading = ConcurrentHashMap.newKeySet();
    // one file after another, so that opening many does not start as many processes
    private final ExecutorService reader =
            AppExecutorUtil.createBoundedApplicationPoolExecutor("Stau Metro new code", 1);
    private final Alarm rest = new Alarm(Alarm.ThreadToUse.POOLED_THREAD, this);
    private final ProgressIndicator life = new ProgressIndicatorBase();

    NewCode(@NotNull Project project) {
        this.project = project;
    }

    /// What a file is compared with.
    ///
    /// @param of   what tells the version from others, or `null` if there is none
    /// @param text its text, or `null` if the file was not there
    private record Base(@NotNull State state, @Nullable @NonNls String branch, @Nullable Object of,
                        @Nullable String text) {
    }

    // The lines of a version of a file that are new
    private record Compared(long stamp, @NotNull Base base, @NotNull ChangedRanges ranges) {
    }

    /// Whether the new code of a file is known.
    public enum State {
        /// The version to compare with has not been read yet.
        PENDING,
        KNOWN,
        /// The file is not under version control.
        NOT_IN_VCS,
        /// The version to compare with could not be read.
        UNREADABLE
    }

    /// The new code of one version of a file. A snapshot: it can be read from any thread, and holds no PSI.
    public static final class InFile {

        private final Base base;
        private final ChangedRanges ranges;

        private InFile(Base base, ChangedRanges ranges) {
            this.base = base;
            this.ranges = ranges;
        }

        public @NotNull State state() {
            return base.state();
        }

        /// The branch that the code is new since, or `null` if it is since the last commit.
        public @Nullable @NonNls String branch() {
            return base.branch();
        }

        /// Whether to show an element with this text. All of them, when the new code cannot be told.
        public boolean includes(@NotNull TextRange element) {
            return switch (base.state()) {
                case PENDING -> false;
                case KNOWN -> ranges.touch(element);
                case NOT_IN_VCS, UNREADABLE -> true;
            };
        }
    }

    public static @NotNull NewCode getInstance(@NotNull Project project) {
        return project.getService(NewCode.class);
    }

    /// Whether the IDE can tell which code is new: it has version control support.
    public static boolean isAvailable() {
        return BaseVersionProvider.EP_NAME.hasAnyExtensions();
    }

    /// Whether the editor shows only the new code.
    public static boolean isOn() {
        return StauMetroConfig.getInstance().isOnlyNewCode();
    }

    /// Changes the option, and shows the open files of every project with it.
    public static void setOn(boolean on) {
        if (on != isOn()) {
            StauMetroConfig.getInstance().setOnlyNewCode(on);
            EditorRefresh.restartHighlighting(project -> true);
        }
    }

    /// Whether the editor shows the metrics of the element: always but for one that is not new while the option is on.
    /// Inside a read action.
    ///
    /// @param element a class or a method, or the word in it that a problem marks: its name, or the first that it has
    public static boolean shows(@NotNull PsiElement element) {
        if (!isOn() || element instanceof PsiFile) {
            return true;
        }
        final PsiElement whole = element.getFirstChild() == null ? element.getParent() : element;
        return getInstance(whole.getProject()).of(whole.getContainingFile()).includes(whole.getTextRange());
    }

    /// The new code of the file as it is now, with the edits that are not saved. Inside a read action, in any thread; if
    /// the version to compare with is not known, it is read in the background and the file is highlighted again.
    public @NotNull InFile of(@NotNull PsiFile file) {
        final VirtualFile virtualFile = file.getOriginalFile().getVirtualFile();
        // the example of a page of the settings, for one, is in no project
        if (virtualFile == null || virtualFile instanceof LightVirtualFile) {
            return new InFile(new Base(State.NOT_IN_VCS, null, null, null), ChangedRanges.ALL);
        }
        final Base base = bases.get(virtualFile);
        if (base == null) {
            readLater(virtualFile);
            return new InFile(new Base(State.PENDING, null, null, null), ChangedRanges.ALL);
        }
        return new InFile(base, base.text() == null ? ChangedRanges.ALL : rangesOf(file, base));
    }

    private static ChangedRanges rangesOf(PsiFile file, Base base) {
        final long stamp = file.getModificationStamp();
        final Compared known = file.getUserData(COMPARED);
        if (known != null && known.stamp() == stamp && known.base() == base) {
            return known.ranges();
        }
        final ChangedRanges ranges = ChangedRanges.between(base.text(), file.getText());
        file.putUserData(COMPARED, new Compared(stamp, base, ranges));
        return ranges;
    }

    // ---------- the versions to compare with

    /// Tells that the version control system of the project may have others now: a commit, another branch, a file added...
    /// From any thread.
    public static void versionsChanged(@NotNull Project project) {
        final NewCode known = project.isDisposed() ? null : project.getServiceIfCreated(NewCode.class);
        if (known == null) {
            return;
        }
        BaseVersionProvider.EP_NAME.getExtensionList().forEach(provider -> provider.versionsChanged(project));
        if (!known.bases.isEmpty()) {
            known.rest.cancelAllRequests();
            known.rest.addRequest(known::readAgain, REST_MS);
        }
    }

    private void readAgain() {
        final FileEditorManager editors = FileEditorManager.getInstance(project);
        bases.keySet().removeIf(file -> !isOn() || !file.isValid() || !editors.isFileOpen(file));
        bases.keySet().forEach(this::readLater);
    }

    private void readLater(VirtualFile file) {
        if (!project.isDisposed() && reading.add(file)) {
            reader.execute(() -> {
                // whoever asks from now on may have seen a change that this reading does not
                reading.remove(file);
                if (read(file)) {
                    EditorRefresh.newCodeChanged(project, file);
                }
            });
        }
    }

    // Whether there is another version than the one known
    private boolean read(VirtualFile file) {
        final Ref<Base> found = new Ref<>();
        try {
            ProgressManager.getInstance().executeProcessUnderProgress(() -> found.set(baseOf(file)), life);
        } catch (ProcessCanceledException e) {
            // the project is being closed
            return false;
        }
        return !found.get().equals(bases.put(file, found.get()));
    }

    private Base baseOf(VirtualFile file) {
        final Base known = bases.get(file);
        try {
            for (final BaseVersionProvider provider : BaseVersionProvider.EP_NAME.getExtensionList()) {
                final BaseVersion version = provider.baseOf(project, file);
                if (version != null) {
                    return known != null && version.id().equals(known.of()) ? known
                            : new Base(State.KNOWN, version.branch(), version.id(), version.text());
                }
            }
            return new Base(State.NOT_IN_VCS, null, null, null);
        } catch (UnreadableChangeException e) {
            LOG.info(e);
        } catch (ProcessCanceledException e) {
            throw e;
        } catch (RuntimeException e) {
            // whatever happens the editor does not stay quiet
            LOG.error(e);
        }
        return new Base(State.UNREADABLE, null, null, null);
    }

    @Override
    public void dispose() {
        life.cancel();
        bases.clear();
    }
}
