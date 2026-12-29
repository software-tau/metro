package stau.metro.settings;

import com.intellij.notification.Notification;
import com.intellij.notification.NotificationAction;
import com.intellij.notification.NotificationType;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.Application;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.ModalityState;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.fileEditor.OpenFileDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.util.JDOMUtil;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.openapi.vfs.newvfs.BulkFileListener;
import com.intellij.openapi.vfs.newvfs.events.VFileEvent;
import org.jdom.Element;
import org.jdom.JDOMException;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.PropertyKey;
import stau.metro.i18n.MetroBundle;
import stau.metro.ui.MetroNotifications;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;

/// The file of `.idea` that a component of the plugin shares with the team ([SharedFiles]), for the component to tell
/// a file that cannot be read, as one with the markers of a merge conflict, from one that is not there. The platform
/// takes both for a component without a state, and writes the file again, without anything that it had, as soon as the
/// component has something to save.
///
/// While the file cannot be read, the component keeps what it had before, changes nothing ([#checkReadable]) and gives
/// the platform nothing to write ([#toSave]). The user is told once, with why and what to do, until the file can be
/// read again, which the component notices by itself.
///
/// The platform calls the component when the content that it reads changes, but takes a file that it cannot read for an
/// empty one. So it says nothing when such a file appears where there was none, nor when it is deleted: this class
/// follows the file on disk for that. From any thread.
public final class SharedFile {

    /// The component whose state is in the file.
    public interface Store {

        /// Takes a state, as the platform would give it: here, the empty one of a file that could not be read and is
        /// not there any more.
        void loadState(@NotNull Element state);

        /// The file cannot be read any more, or can be again. In the EDT.
        void readabilityChanged();
    }

    private static final Logger LOG = Logger.getInstance(SharedFile.class);

    private static final @NonNls String COMPONENT = "component";
    private static final @NonNls String NAME = "name";
    private static final @NonNls String PROJECT = "project";
    // Git writes them at the start of a line, and no XML has them
    private static final Pattern CONFLICT = Pattern.compile("^(?:<{7}|>{7})(?: |$)", Pattern.MULTILINE);

    /// Why a file cannot be read.
    public enum Damage {
        CONFLICT("shared.file.conflict"),
        EMPTY("shared.file.empty"),
        NOT_XML("shared.file.not-xml"),
        /// It is XML, but not of the component.
        FOREIGN("shared.file.foreign"),
        NO_ACCESS("shared.file.no-access");

        private final @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key;

        Damage(@PropertyKey(resourceBundle = MetroBundle.BUNDLE) String key) {
            this.key = key;
        }

        /// That a file cannot be read, why, and what to do.
        ///
        /// @param file the file, as the user knows it
        public @NotNull @Nls String text(@NotNull @NonNls String file) {
            return MetroBundle.message(key, file);
        }
    }

    /// What a file has for a component.
    ///
    /// @param state  the state of the component, without its name; `null` without the file or without that state in it
    /// @param damage why the file cannot be read, or `null` if it can
    private record Content(@Nullable Element state, @Nullable Damage damage) {

        static final Content NOTHING = new Content(null, null);

        static Content damaged(Damage damage) {
            return new Content(null, damage);
        }
    }

    private final Project project;
    private final @NonNls String fileName;
    private final @NonNls String component;
    private final @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String without;
    private final Store store;
    private final Object lock = new Object();
    // Guarded by the lock: the state that the platform and the component exchanged last, in either direction, which is
    // the one that the platform does not write again; null for an empty one
    private @Nullable Element exchanged = null;
    // Guarded by the lock: whether the platform gave the component a state, or none, already
    private boolean loaded = false;
    // Guarded by the lock: whether the component has something of the file
    private boolean hasContent = false;
    // Changed with the lock
    private volatile @Nullable Damage damage = null;
    // In the EDT: what the user was told of the file, until it can be read again
    private @Nullable Notification told = null;

    /// @param component the name of the component in the file
    /// @param without   what happens while the file cannot be read and nothing of it is known
    /// @param store     the component, whose service ends with `lifetime`
    public SharedFile(@NotNull Project project, @NotNull @NonNls String fileName, @NotNull @NonNls String component,
                      @NotNull @PropertyKey(resourceBundle = MetroBundle.BUNDLE) String without, @NotNull Store store,
                      @NotNull Disposable lifetime) {
        this.project = project;
        this.fileName = fileName;
        this.component = component;
        this.without = without;
        this.store = store;
        if (!project.isDefault()) {
            project.getMessageBus().connect(lifetime).subscribe(VirtualFileManager.VFS_CHANGES, new BulkFileListener() {
                @Override
                public void after(@NotNull List<? extends @NotNull VFileEvent> events) {
                    if (concerns(events)) {
                        followLater();
                    }
                }
            });
        }
    }

    /// Why the file of a project cannot be read, whatever the component knows; it reads the file.
    ///
    /// @return the text for the user, or `null` if it can be read or is not there
    public static @Nullable @Nls String problemOf(@Nullable Path file, @NotNull @NonNls String component) {
        final Damage damage = file == null ? null : read(file, component).damage();
        return damage == null ? null : damage.text(file.toString());
    }

    /// Whether the file was last found to be one that cannot be read. It does not read it.
    public boolean isDamaged() {
        return damage != null;
    }

    /// That the file cannot be read, why, and what to do; `null` if it can.
    public @Nullable @Nls String problem() {
        final Damage found = damage;
        return found == null ? null : found.text(SharedFiles.pathOf(project, fileName));
    }

    /// What the plugin does while the file cannot be read.
    public @NotNull @Nls String consequence() {
        synchronized (lock) {
            return MetroBundle.message(hasContent ? "shared.file.kept" : without);
        }
    }

    /// Has the component take a state that the platform gives it, but for the empty one of a file that cannot be read.
    /// To be called for every state, and for the lack of one.
    ///
    /// A file that could not be read counts as one that can be only once the component has the state. A change made
    /// here before that would be lost, as the state would replace it.
    ///
    /// @param take what makes the state that of the component, called at once if it is to be taken
    /// @return whether the component took it
    public boolean accept(@NotNull Element state, @NotNull Runnable take) {
        final boolean empty = isEmpty(state);
        final Content content = empty ? readFile() : Content.NOTHING;
        final boolean first;
        synchronized (lock) {
            first = !loaded;
            loaded = true;
            exchanged = empty ? null : state.clone();
            if (content.damage() == null) {
                hasContent = !empty;
            }
        }
        if (content.damage() != null) {
            settle(content.damage());
            if (first) {
                watch();
            }
            return false;
        }
        try {
            take.run();
        } finally {
            if (damage != null) {
                // as the file is now, since it may have been broken again meanwhile
                settle(readFile().damage());
            }
        }
        return true;
    }

    /// Whether the component can change: its file can be read, or is not there. It looks at the file as it is now, as
    /// the IDE may not have seen a merge outside it yet. The user is told if it cannot be read.
    public boolean checkReadable() {
        if (damage != null) {
            // it may have been repaired without the IDE knowing yet, and then what it has now goes first
            watch();
            return false;
        }
        final Damage found = readFile().damage();
        if (found != null) {
            settle(found);
        }
        return found == null;
    }

    /// What the component gives the platform to save: its state or, while the file cannot be read, what makes the
    /// platform leave the file alone.
    public @NotNull Element toSave(@NotNull Element state) {
        final Element last;
        synchronized (lock) {
            last = exchanged;
        }
        // nothing to write, so there is no need to look at the file
        if (last == null ? isEmpty(state) : JDOMUtil.areElementsEqual(last, state)) {
            return state;
        }
        if (!checkReadable()) {
            return last == null ? new Element("state") : last.clone();
        }
        synchronized (lock) {
            exchanged = isEmpty(state) ? null : state.clone();
            hasContent = exchanged != null;
        }
        return state;
    }

    // ---------- the file

    private Content readFile() {
        final Path file = project.isDefault() ? null : SharedFiles.fileOf(project, fileName);
        return file == null ? Content.NOTHING : read(file, component);
    }

    private static Content read(Path file, @NonNls String component) {
        final byte[] bytes;
        try {
            if (!Files.isRegularFile(file)) {
                return Content.NOTHING;
            }
            bytes = Files.readAllBytes(file);
        } catch (NoSuchFileException e) {
            return Content.NOTHING;
        } catch (IOException e) {
            LOG.warn("Cannot read " + file, e);
            return Content.damaged(Damage.NO_ACCESS);
        }
        if (bytes.length == 0) {
            return Content.damaged(Damage.EMPTY);
        }
        final Element root;
        try {
            root = JDOMUtil.load(bytes);
        } catch (IOException | JDOMException e) {
            LOG.info("Not XML: " + file, e);
            return Content.damaged(CONFLICT.matcher(new String(bytes, StandardCharsets.UTF_8)).find()
                    ? Damage.CONFLICT : Damage.NOT_XML);
        }
        final Element found = stateIn(root, component);
        if (found != null) {
            return isEmpty(found) ? Content.NOTHING : new Content(found, null);
        }
        // the file of a whole project has other components, and one that the platform wrote may be left without any
        return SharedFiles.isProjectFile(file) || PROJECT.equals(root.getName()) && root.getChildren().isEmpty()
                ? Content.NOTHING : Content.damaged(Damage.FOREIGN);
    }

    // As the platform gives it, without the name
    private static @Nullable Element stateIn(Element root, @NonNls String component) {
        final List<Element> components = COMPONENT.equals(root.getName()) ? List.of(root) : root.getChildren(COMPONENT);
        for (final Element element : components) {
            if (component.equals(element.getAttributeValue(NAME))) {
                final Element state = element.clone();
                state.removeAttribute(NAME);
                return state;
            }
        }
        return null;
    }

    // Without content and without attributes, but for the name, which the platform may leave
    private static boolean isEmpty(Element state) {
        return state.getChildren().isEmpty() && state.getAttributes().stream()
                .allMatch(attribute -> attribute.getName().equals(NAME));
    }

    // ---------- the changes on disk

    private boolean concerns(List<? extends VFileEvent> events) {
        final Path file = SharedFiles.fileOf(project, fileName);
        if (file == null) {
            return false;
        }
        final String path = FileUtil.toSystemIndependentName(file.toString());
        // the file, or a directory that it is in
        return events.stream().map(VFileEvent::getPath).anyMatch(changed -> path.startsWith(changed)
                && (path.length() == changed.length() || path.charAt(changed.length()) == '/'));
    }

    private void followLater() {
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            if (!project.isDisposed()) {
                follow();
            }
        });
    }

    private void follow() {
        final boolean known;
        final Element last;
        synchronized (lock) {
            known = loaded;
            last = exchanged;
        }
        // the platform is about to give the first state
        if (!known) {
            return;
        }
        final Content content = readFile();
        if (content.damage() != null) {
            settle(content.damage());
        } else if (damage != null) {
            if (content.state() == null) {
                // for the platform there was nothing before either, so it does not say it
                store.loadState(new Element("state"));
            } else if (last != null && JDOMUtil.areElementsEqual(last, content.state())) {
                // as it was before, so quickly that the platform saw no change
                settle(null);
            }
            // else the platform has seen another content and gives it
        }
    }

    // Has the IDE look at the file, so that it knows of its changes from now on
    private void watch() {
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            final Path file = project.isDisposed() ? null : SharedFiles.fileOf(project, fileName);
            final VirtualFile known =
                    file == null ? null : LocalFileSystem.getInstance().refreshAndFindFileByNioFile(file);
            if (known != null) {
                known.refresh(true, false);
            }
        });
    }

    // ---------- telling

    private void settle(@Nullable Damage found) {
        final boolean changed;
        synchronized (lock) {
            changed = (damage == null) != (found == null);
            damage = found;
        }
        if (!changed) {
            return;
        }
        if (found != null) {
            LOG.warn(SharedFiles.fileOf(project, fileName) + " cannot be read (" + found + "), so it is kept as it is");
        }
        // never at once: the platform may be creating the component, and who is told asks for it
        ApplicationManager.getApplication().invokeLater(() -> {
            store.readabilityChanged();
            tell();
        }, ModalityState.nonModal(), project.getDisposed());
    }

    // In the EDT. Once until the file can be read again; the CI command says it as an error
    private void tell() {
        final Application application = ApplicationManager.getApplication();
        final String problem = problem();
        if (problem == null) {
            if (told != null) {
                told.expire();
                told = null;
            }
            return;
        }
        if (told != null || application.isHeadlessEnvironment() && !application.isUnitTestMode()) {
            return;
        }
        told = MetroNotifications.create(NotificationType.WARNING, MetroBundle.message("shared.file.title"),
                StringUtil.escapeXmlEntities(problem) + "<br>" + consequence() + " "
                        + MetroBundle.message("shared.file.untouched"));
        told.addAction(NotificationAction.createSimple(MetroBundle.messagePointer("shared.file.open"), this::open));
        told.notify(project);
    }

    /// Opens the file in the editor, for the user to repair it. In the EDT.
    public void open() {
        final Path file = SharedFiles.fileOf(project, fileName);
        final VirtualFile found = file == null ? null : LocalFileSystem.getInstance().findFileByNioFile(file);
        if (found != null) {
            new OpenFileDescriptor(project, found).navigate(true);
        }
    }
}
