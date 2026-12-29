package stau.metro.profile;

import com.intellij.ide.SaveAndSyncHandler;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import org.jdom.Element;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.SharedFile;
import stau.metro.settings.SharedFiles;
import stau.metro.sharing.SharedFilesCheck;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/// The project profiles of a project ([ProfileOrigin#PROJECT]): stored by the platform in
/// `.idea/stau-metro-profiles.xml`, so that everyone who opens the project, and a CI job that checks it out, uses
/// them. The platform reads the file again when it changes on disk (a pull, a checkout) and deletes it when there are
/// no project profiles.
///
/// The file is meant to be reviewed in diffs: the profiles are sorted by name and the metrics of each by id, and a
/// metric that is disabled and inherits its thresholds is left out (see [MetricsProfileXml#compactElement]). The
/// metrics no provider offers now are written back as they were read.
///
/// Nothing in the file is lost when it is written: until a profile is saved or deleted here, the platform gets back
/// what it read; then, what was not read as a profile, such as one whose name is not valid, goes after the profiles as it
/// was. A file in a format this version does not know is never written ([#checkWritable]). Nor is one that cannot be
/// read, as with a merge conflict, which is not taken for a missing one ([SharedFile]): the profiles that it had before
/// stay.
///
/// What the platform saves is the state of each profile when it was last saved ([#save]), not the live profile: the
/// profile dialog edits profiles in place until Apply, and a background save must not write edits that Cancel undoes.
///
/// The profiles are changed in the EDT; [#getProfile] may be called from any thread, as the editor does.
@Service(Service.Level.PROJECT)
@State(name = ProjectProfiles.COMPONENT_NAME, storages = @Storage(ProjectProfiles.FILE_NAME))
public final class ProjectProfiles implements PersistentStateComponent<Element>, Disposable {

    /// The file in `.idea/` that holds the project profiles.
    public static final @NonNls String FILE_NAME = "stau-metro-profiles.xml";
    /// The name of the component in the file.
    public static final @NonNls String COMPONENT_NAME = "StauMetroProfiles";

    /// The version of the format of the file, and of the export files ([ProfileTransfer]).
    public static final int FORMAT_VERSION = 1;

    static final @NonNls String FORMAT_VERSION_ATTRIBUTE = "formatVersion";

    private static final Logger LOG = Logger.getInstance(ProjectProfiles.class);

    private final Project project;
    private final SharedFile file;
    private final Object lock = new Object();
    // The elements of the profiles as last saved, by name: what getState writes. Guarded by the lock
    private final Map<String, Element> saved = new TreeMap<>();
    // Guarded by the lock: the state as read from the file, which the platform gets back until a profile is saved or
    // deleted here; null without a file or once one was
    private @Nullable Element loaded = null;
    // Guarded by the lock: what the file has and is not a profile of this store
    private final List<Element> unread = new ArrayList<>();
    // Guarded by the lock: whether the file has a format this version does not know
    private boolean readOnly = false;
    // The live profiles by name, built from the saved elements the first time they are asked for
    private volatile @Nullable Map<String, MetricsProfile> profiles = null;

    public ProjectProfiles(@NotNull Project project) {
        this.project = project;
        file = new SharedFile(project, FILE_NAME, COMPONENT_NAME, "shared.file.without.profiles",
                new SharedFile.Store() {
                    @Override
                    public void loadState(@NotNull Element state) {
                        ProjectProfiles.this.loadState(state);
                    }

                    @Override
                    public void readabilityChanged() {
                        // the profiles stay as they are, and a change of one asks whether it can be saved
                    }
                }, this);
    }

    public static @NotNull ProjectProfiles getInstance(@NotNull Project project) {
        return project.getService(ProjectProfiles.class);
    }

    /// Whether the project can hold project profiles: not the default project, which is only a template.
    public static boolean isAvailable(@Nullable Project project) {
        return project != null && !project.isDefault() && !project.isDisposed();
    }

    @NotNull Project getProject() {
        return project;
    }

    /// The profiles of the project, by name.
    public @NotNull List<MetricsProfile> getProfiles() {
        final List<MetricsProfile> list = new ArrayList<>(profiles().values());
        list.sort(Comparator.comparing(MetricsProfile::getName));
        return list;
    }

    /// The profile with exactly this name, or `null`.
    public @Nullable MetricsProfile getProfile(@NotNull String name) {
        return profiles().get(name);
    }

    /// Whether the file has a profile with this name that was left out because the name is not valid
    /// ([ProfileNames#isValid]). The IDE does not give such a name, but a file written by hand can have it.
    public boolean leftOutForItsName(@NotNull String name) {
        if (ProfileNames.isValid(name)) {
            return false;
        }
        synchronized (lock) {
            return unread.stream().anyMatch(element -> MetricsProfileXml.ROOT_ELEMENT.equals(element.getName())
                    && name.equals(element.getAttributeValue("name")));
        }
    }

    /// Whether a profile of the project has this name, ignoring case, as for the IDE profiles: the two kinds share the
    /// rules of names, so that a profile can be copied from one to the other.
    public boolean profileExists(@NotNull String name) {
        return profiles().keySet().stream().anyMatch(each -> each.equalsIgnoreCase(name));
    }

    /// Whether this very profile is one of the project.
    public boolean holds(@NotNull MetricsProfile profile) {
        return profiles().values().stream().anyMatch(each -> each == profile);
    }

    @Override
    public @NotNull Element getState() {
        return file.toSave(state());
    }

    private Element state() {
        synchronized (lock) {
            if (loaded != null) {
                return loaded.clone();
            }
            final Element state = new Element("state");
            if (!saved.isEmpty() || !unread.isEmpty()) {
                // Without profiles the state stays empty, and the platform deletes the file
                state.setAttribute(FORMAT_VERSION_ATTRIBUTE, String.valueOf(FORMAT_VERSION));
                saved.values().forEach(element -> state.addContent(element.clone()));
                unread.forEach(element -> state.addContent(element.clone()));
            }
            return state;
        }
    }

    /// Takes the profiles of the file. When the profiles were already in use (the file changed on disk), they are
    /// built again, and the listeners of [MetricsProfileRepository#PROFILE_CHANGED] told. While the file cannot be
    /// read, those of before stay.
    @Override
    public void loadState(@NotNull Element state) {
        file.accept(state, () -> take(state));
    }

    private void take(@NotNull Element state) {
        final String version = state.getAttributeValue(FORMAT_VERSION_ATTRIBUTE);
        final boolean unknownFormat = version != null && ProfileTransfer.parseVersion(version) != FORMAT_VERSION;
        if (unknownFormat) {
            LOG.warn("The project profiles of " + project + " have format version " + version + "; this version of "
                    + "Stau Metro reads version " + FORMAT_VERSION + ", as far as it can, and does not write the file");
        }
        final Map<String, Element> read = new TreeMap<>();
        final Map<String, String> lowerCase = new TreeMap<>();
        final List<Element> left = new ArrayList<>();
        for (Element element : state.getChildren()) {
            if (!MetricsProfileXml.ROOT_ELEMENT.equals(element.getName())) {
                left.add(element.clone());
                continue;
            }
            final String name = element.getAttributeValue("name");
            if (name == null || !ProfileNames.isValid(name)) {
                LOG.warn("Project profile '" + name + "' of " + project + " not loaded: the name is not valid");
                left.add(element.clone());
                continue;
            }
            final String other = lowerCase.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
            if (other != null) {
                LOG.warn("Project profile '" + name + "' of " + project + " not loaded: '" + other
                        + "' has the same name");
                left.add(element.clone());
                continue;
            }
            read.put(name, element.clone());
        }
        final boolean inUse;
        synchronized (lock) {
            saved.clear();
            saved.putAll(read);
            unread.clear();
            unread.addAll(left);
            loaded = state.getChildren().isEmpty() && !unknownFormat ? null : state.clone();
            readOnly = unknownFormat;
            inUse = profiles != null;
        }
        if (inUse) {
            if (ApplicationManager.getApplication().isDispatchThread()) {
                reloadAll();
            } else {
                ApplicationManager.getApplication().invokeLater(this::reloadAll, project.getDisposed());
            }
        }
    }

    @Override
    public void noStateLoaded() {
        loadState(new Element("state"));
    }

    @Override
    public void dispose() {
        final MetricsProfileRepository repository =
                ApplicationManager.getApplication().getServiceIfCreated(MetricsProfileRepository.class);
        if (repository != null) {
            repository.projectClosed(this);
        }
    }

    /// The profiles if they were asked for already, else none: what a provider that comes or goes has to update.
    @NotNull List<MetricsProfile> loadedProfiles() {
        final Map<String, MetricsProfile> current = profiles;
        return current == null ? List.of() : new ArrayList<>(current.values());
    }

    /// The file, which tells whether it can be read.
    public @NotNull SharedFile getFile() {
        return file;
    }

    /// Why the profiles of the project cannot be changed here, in the language of the plugin: the file cannot be read,
    /// or is in a format that this version does not know, which writing it would lose. It does not read the file,
    /// unlike [#checkWritable].
    ///
    /// @return `null` if they can
    public @Nullable @Nls String problem() {
        final String damage = file.problem();
        if (damage != null) {
            return damage;
        }
        synchronized (lock) {
            return readOnly ? MetroBundle.message("project.file.unknown-format",
                    SharedFiles.pathOf(project, FILE_NAME)) : null;
        }
    }

    /// Checks that the profiles of the project can be changed here ([#problem]), looking at the file as it is now.
    ///
    /// @throws IOException if they cannot, with the reason in the language of the plugin
    public void checkWritable() throws IOException {
        file.checkReadable();
        final String problem = problem();
        if (problem != null) {
            throw new IOException(problem);
        }
    }

    /// Adds the profile to the project and saves it.
    ///
    /// @throws IOException if the file is not to be written ([#checkWritable]); nothing changes then, as when the
    ///                     profile is saved or deleted
    void add(@NotNull MetricsProfile profile) throws IOException {
        checkWritable();
        profile.setProjectStore(this);
        profiles().put(profile.getName(), profile);
        save(profile);
    }

    /// Makes the profile, as it is now, what the platform saves, and asks the platform to save the project soon. Tells
    /// the user if Git ignores the file, as the team would not get the profile.
    void save(@NotNull MetricsProfile profile) throws IOException {
        checkWritable();
        final Element element = MetricsProfileXml.compactElement(profile, profile.storedName());
        synchronized (lock) {
            saved.put(profile.getName(), element);
            loaded = null;
        }
        profile.written();
        scheduleSave();
        SharedFilesCheck.getInstance(project).written(FILE_NAME);
    }

    void delete(@NotNull MetricsProfile profile) throws IOException {
        checkWritable();
        profiles().values().removeIf(each -> each == profile || each.getName().equals(profile.getName()));
        synchronized (lock) {
            saved.remove(profile.getName());
            loaded = null;
        }
        scheduleSave();
    }

    /// The profile as it was last saved, in the place of the given one; `null` if it was never saved.
    @Nullable MetricsProfile reload(@NotNull MetricsProfile profile) {
        final Element element;
        synchronized (lock) {
            element = saved.get(profile.getName());
        }
        final MetricsProfile loaded = element == null ? null : build(element);
        if (loaded != null) {
            final Map<String, MetricsProfile> current = profiles();
            current.values().removeIf(each -> each == profile || each.getName().equals(loaded.getName()));
            current.put(loaded.getName(), loaded);
        }
        return loaded;
    }

    // In the EDT: the file changed on disk. Every profile is built again, and the selection follows its name
    private void reloadAll() {
        if (project.isDisposed()) {
            return;
        }
        final Map<String, MetricsProfile> before = profiles();
        final Map<String, MetricsProfile> after = new ConcurrentHashMap<>();
        synchronized (lock) {
            for (Element element : saved.values()) {
                final MetricsProfile profile = build(element);
                if (profile != null) {
                    after.put(profile.getName(), profile);
                }
            }
            profiles = after;
        }
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        repository.projectProfilesReloaded(this, before);
        final List<String> names = new ArrayList<>(before.keySet());
        after.keySet().stream().filter(name -> !before.containsKey(name)).forEach(names::add);
        names.forEach(MetricsProfileRepository::publishProfileChanged);
    }

    private Map<String, MetricsProfile> profiles() {
        Map<String, MetricsProfile> current = profiles;
        if (current == null) {
            synchronized (lock) {
                current = profiles;
                if (current == null) {
                    current = new ConcurrentHashMap<>();
                    for (Element element : saved.values()) {
                        final MetricsProfile profile = build(element);
                        if (profile != null) {
                            current.put(profile.getName(), profile);
                        }
                    }
                    profiles = current;
                }
            }
        }
        return current;
    }

    private @Nullable MetricsProfile build(Element element) {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile profile = MetricsProfileXml.read(element, repository);
        if (profile == null) {
            return null;
        }
        repository.complete(profile);
        profile.setProjectStore(this);
        return profile;
    }

    private void scheduleSave() {
        // A test saves the project when it wants to look at the file
        if (!project.isDefault() && !ApplicationManager.getApplication().isUnitTestMode()) {
            SaveAndSyncHandler.getInstance().scheduleProjectSave(project);
        }
    }
}
