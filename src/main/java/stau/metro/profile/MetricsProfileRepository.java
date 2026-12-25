package stau.metro.profile;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.extensions.ExtensionPointListener;
import com.intellij.openapi.extensions.PluginDescriptor;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.util.messages.Topic;
import kotlinx.coroutines.CoroutineScope;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.TestOnly;
import stau.metro.core.Metric;
import stau.metro.core.MetricProvider;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.MetroBundle;
import stau.metro.settings.StauMetroConfig;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/// The metrics and the profiles of the plugin: the metrics that the [MetricProvider]s offer, the prebuilt profiles
/// they define, the IDE profiles stored in files of the IDE configuration, the project profiles of each project
/// ([ProjectProfiles]), and which of them is selected. It follows the providers that come and go: the profiles gain
/// the metrics of a provider that is loaded and keep the settings of one that is unloaded.
///
/// The "user profiles" of this class are the IDE profiles; the methods that take a project also see its project
/// profiles. An IDE profile and a project profile may have the same name.
///
/// The profiles are for the EDT; the metrics may be asked for from any thread. The editor (`stau.metro.editor`)
/// looks profiles up from the threads of highlighting, as a run reads its profile from its own thread: only the
/// lookups [#getSelectedProfile], [#getProfileByName], [#getPrebuiltProfile] and [ProjectProfiles#getProfile], never
/// an iteration.
@Service(Service.Level.APP)
public final class MetricsProfileRepository implements MetricRepository {

    /// Published on the application message bus with the name of a stored profile that was saved or reloaded, or
    /// whose metrics changed because a provider came or went.
    public static final Topic<ProfileChangeListener> PROFILE_CHANGED =
            new Topic<>("Stau Metro profile changed", ProfileChangeListener.class);

    /// Published on the application message bus with the profile that [#setSelectedProfile] or [#restoreSelection]
    /// selects, when it is not the one selected before.
    public static final Topic<ProfileSelectionListener> PROFILE_SELECTED =
            new Topic<>("Stau Metro profile selected", ProfileSelectionListener.class);

    // by id
    private final Map<String, Metric> metrics = new ConcurrentHashMap<>();
    // by id
    private final Map<String, MetricsProfile> prebuiltProfiles = new LinkedHashMap<>();
    // by name
    private final Map<String, MetricsProfile> userProfiles = new LinkedHashMap<>();
    // volatile: the editor reads it from the threads of highlighting
    private volatile @Nullable MetricsProfile selected = null;

    /// The selection of the whole IDE at some moment, whatever each project sees of it ([#currentSelection]).
    ///
    /// @param profile   the selected profile, which may be a project profile of any open project; `null` while the
    ///                  settings name a project profile that no open project has selected again
    /// @param name      the name of the profile in the settings, or its id if it is a prebuilt one
    /// @param prebuilt  whether the settings name a prebuilt profile
    /// @param inProject whether the settings name a project profile
    public record Selection(@Nullable MetricsProfile profile, @NotNull String name, boolean prebuilt,
                            boolean inProject) {

        private boolean namesTheSameAs(Selection other) {
            return name.equals(other.name) && prebuilt == other.prebuilt && inProject == other.inProject;
        }
    }

    // The platform hands the service a scope that it cancels when it disposes the service: the listener of the
    // providers dies with it, so that unloading the plugin releases it. The listener goes on the point itself: the
    // ExtensionPointName variant with a scope is internal API in 2026.2, and the one with a Disposable is deprecated
    private MetricsProfileRepository(@NotNull CoroutineScope scope) {
        final List<PrebuiltMetricProfile> definitions = new ArrayList<>();
        for (MetricProvider provider : MetricProvider.EXTENSION_POINT_NAME.getExtensionList()) {
            registerMetrics(provider);
            definitions.addAll(provider.getPrebuiltProfiles());
        }
        applyPrebuilt(definitions);
        for (MetricsProfile profile : ProfileStorage.loadAll(this)) {
            complete(profile);
            userProfiles.put(profile.getName(), profile);
        }
        final ExtensionPointListener<MetricProvider> listener = new ExtensionPointListener<>() {
            @Override
            public void extensionAdded(@NotNull MetricProvider provider, @NotNull PluginDescriptor pluginDescriptor) {
                providerAdded(provider);
            }

            @Override
            public void extensionRemoved(@NotNull MetricProvider provider, @NotNull PluginDescriptor pluginDescriptor) {
                providerRemoved(provider);
            }
        };
        MetricProvider.EXTENSION_POINT_NAME.getPoint().addExtensionPointListener(scope, false, listener);
    }

    public static MetricsProfileRepository getInstance() {
        return ApplicationManager.getApplication().getService(MetricsProfileRepository.class);
    }

    /// Writes the profile to its file, or to its project, and tells the listeners of [#PROFILE_CHANGED].
    ///
    /// @throws IllegalArgumentException if the profile is a prebuilt one, which is read-only
    public static void persistProfile(MetricsProfile profile) throws IOException {
        if (profile.isPrebuilt()) {
            throw new IllegalArgumentException("The prebuilt profile '" + profile.getName() + "' is read-only");
        }
        final ProjectProfiles store = profile.projectStore();
        if (store != null) {
            store.save(profile);
        } else {
            ProfileStorage.save(profile);
        }
        publishProfileChanged(profile.getName());
    }

    @TestOnly
    @NotNull
    public static File profileFile(@NotNull String profileName) {
        return ProfileStorage.fileFor(profileName);
    }

    public static void publishProfileChanged(@NotNull String profileName) {
        ApplicationManager.getApplication().getMessageBus().syncPublisher(PROFILE_CHANGED)
                .profileChanged(profileName);
    }

    /// The profile selected at start: the stored one if it still exists, else the Quick health check, else the
    /// first prebuilt one, else the first user one.
    ///
    /// @param userProfiles     by name
    /// @param prebuiltProfiles by id
    @NotNull
    static MetricsProfile chooseInitialProfile(String stored, boolean storedIsPrebuilt,
                                               Map<String, MetricsProfile> userProfiles,
                                               Map<String, MetricsProfile> prebuiltProfiles) {
        final MetricsProfile found = storedIsPrebuilt ? prebuiltProfiles.get(stored) : userProfiles.get(stored);
        if (found != null) {
            return found;
        }
        final MetricsProfile quick = prebuiltProfiles.get(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        if (quick != null) {
            return quick;
        }
        if (!prebuiltProfiles.isEmpty()) {
            return prebuiltProfiles.values().iterator().next();
        }
        if (!userProfiles.isEmpty()) {
            return userProfiles.values().iterator().next();
        }
        throw new IllegalStateException("There are no metrics profiles");
    }

    public String generateNewProfileName() {
        return generateNewProfileName(MetroBundle.message("ui.profile.suggested-name"));
    }

    public String generateNewProfileName(@NotNull String baseName) {
        return ProfileNames.nextFree(baseName, this::profileExists);
    }

    /// `baseName`, or the first free name after it, among the IDE profiles or, with a project, among its project
    /// profiles.
    public String generateNewProfileName(@NotNull String baseName, @Nullable Project inProject) {
        return ProfileNames.nextFree(baseName, name -> profileExists(name, inProject));
    }

    /**
     * The name to suggest for a copy of a profile, "Copy of X": never that of the original, also when that is a built-in
     * profile, whose name is free for another, so that the two can be told apart.
     */
    @NotNull
    public String generateCopyName(@NotNull String original, @Nullable Project inProject) {
        final boolean copy = original.startsWith(MetroBundle.message("ui.profile.copy-name", ""));
        return generateNewProfileName(copy ? original : MetroBundle.message("ui.profile.copy-name", original), inProject);
    }

    @Override
    @Nullable
    public Metric getMetric(String id) {
        return metrics.get(id);
    }

    /// The prebuilt profiles in the order of [PrebuiltMetricProfile#DISPLAY_ORDER], then the IDE profiles by name.
    public MetricsProfile[] getProfiles() {
        return getProfiles(null);
    }

    /// The prebuilt profiles in the order of [PrebuiltMetricProfile#DISPLAY_ORDER], then the IDE profiles by name,
    /// then the project profiles of the project, if one is given, by name.
    public MetricsProfile[] getProfiles(@Nullable Project project) {
        final List<MetricsProfile> profiles = new ArrayList<>(prebuiltProfiles.values());
        profiles.sort(Comparator.comparingInt(profile -> PrebuiltMetricProfile.displayRank(profile.getPrebuiltId())));
        profiles.addAll(userProfiles.values().stream().sorted(Comparator.comparing(MetricsProfile::getName)).toList());
        if (project != null && ProjectProfiles.isAvailable(project)) {
            profiles.addAll(ProjectProfiles.getInstance(project).getProfiles());
        }
        return profiles.toArray(MetricsProfile.EMPTY_ARRAY);
    }

    /// The profile selected last, in whichever project. See [#getSelectedProfile(Project)] for the one of a project.
    @Nullable
    public MetricsProfile getSelectedProfile() {
        return getSelectedProfile(null);
    }

    /// The selected profile as a project sees it. A project profile is the selection only in its own project: another
    /// project sees its own project profile of that name if it has one, else the profile chosen at start when
    /// nothing is stored (the Quick health check). Without a project, the selection is returned as it is.
    @Nullable
    public MetricsProfile getSelectedProfile(@Nullable Project project) {
        final MetricsProfile current = selected;
        if (current != null) {
            final ProjectProfiles store = current.projectStore();
            if (store == null || project == null || store.getProject() == project) {
                return current;
            }
            final MetricsProfile same = projectProfile(project, current.getName());
            return same != null ? same : defaultProfile();
        }
        if (prebuiltProfiles.isEmpty() && userProfiles.isEmpty()) {
            return null;
        }
        final StauMetroConfig config = StauMetroConfig.getInstance();
        if (config.isSelectedProfileInProject()) {
            final MetricsProfile found = project == null ? null : projectProfile(project, config.getSelectedProfile());
            if (found != null) {
                selected = found;
                return found;
            }
            // Another project may have it: nothing is remembered
            return defaultProfile();
        }
        final MetricsProfile chosen = chooseInitialProfile(config.getSelectedProfile(),
                config.isSelectedProfilePrebuilt(), userProfiles, prebuiltProfiles);
        selected = chosen;
        return chosen;
    }

    private static @Nullable MetricsProfile projectProfile(@NotNull Project project, @NotNull String name) {
        return ProjectProfiles.isAvailable(project) ? ProjectProfiles.getInstance(project).getProfile(name) : null;
    }

    // What is selected when nothing that is stored can be
    private MetricsProfile defaultProfile() {
        return chooseInitialProfile("", false, userProfiles, prebuiltProfiles);
    }

    /// Selects the profile and remembers the choice in the settings: a prebuilt profile by its id, an IDE or a project
    /// one by its name. If it was not the selected profile, tells the listeners of [#PROFILE_SELECTED].
    public void setSelectedProfile(MetricsProfile profile) {
        final MetricsProfile previous = selected;
        selected = profile;
        if (profile != null) {
            final StauMetroConfig config = StauMetroConfig.getInstance();
            config.setSelectedProfilePrebuilt(profile.isPrebuilt());
            config.setSelectedProfileInProject(profile.isProjectProfile());
            config.setSelectedProfile(profile.isPrebuilt() ? profile.getPrebuiltId() : profile.getName());
            if (profile != previous) {
                ApplicationManager.getApplication().getMessageBus().syncPublisher(PROFILE_SELECTED)
                        .profileSelected(profile);
            }
        }
    }

    /// The selection as it is, for a dialog that changes it while it is open to put it back ([#restoreSelection]) when
    /// it is cancelled. The profile that a project sees ([#getSelectedProfile(Project)]) will not do for that: it may
    /// stand for a project profile of another project, which would then lose the selection.
    public @NotNull Selection currentSelection() {
        // reads the settings the first time
        getSelectedProfile();
        final StauMetroConfig config = StauMetroConfig.getInstance();
        return new Selection(selected, config.getSelectedProfile(), config.isSelectedProfilePrebuilt(),
                config.isSelectedProfileInProject());
    }

    /// Selects again what was selected, in its current version ([#currentVersionOf]). A profile deleted since has none,
    /// and what was selected in its place stays.
    public void restoreSelection(@NotNull Selection before) {
        if (before.profile() != null) {
            final MetricsProfile stored = currentVersionOf(before.profile());
            if (stored != null && stored != selected) {
                setSelectedProfile(stored);
            }
            return;
        }
        if (before.namesTheSameAs(currentSelection())) {
            return;
        }
        // of a project that is not open, which selects it again by its name when it opens
        final StauMetroConfig config = StauMetroConfig.getInstance();
        config.setSelectedProfilePrebuilt(before.prebuilt());
        config.setSelectedProfileInProject(before.inProject());
        config.setSelectedProfile(before.name());
        selected = null;
        final MetricsProfile seen = getSelectedProfile();
        if (seen != null) {
            ApplicationManager.getApplication().getMessageBus().syncPublisher(PROFILE_SELECTED).profileSelected(seen);
        }
    }

    /// Deletes the file of the profile, or removes it from its project, and forgets it. If the file cannot be deleted
    /// the profile stays.
    public void deleteProfile(MetricsProfile profile) throws IOException {
        if (profile.isPrebuilt()) {
            return;
        }
        final ProjectProfiles store = profile.projectStore();
        if (store != null) {
            store.delete(profile);
        } else {
            ProfileStorage.delete(profile);
            userProfiles.values().removeIf(each -> each == profile || each.getName().equals(profile.getName()));
        }
        StauMetroConfig.getInstance().removeDisplaySpecification(profile);
        final MetricsProfile current = selected;
        if (current == profile || current != null && !current.isPrebuilt() && current.projectStore() == store
                && current.getName().equals(profile.getName())) {
            selected = null;
            final MetricsProfile next = getSelectedProfile();
            if (next != null) {
                // the settings no longer name the deleted profile
                setSelectedProfile(next);
            }
        }
    }

    /// Whether the repository holds this very profile, as a prebuilt, an IDE or a project one.
    public boolean isStored(@NotNull MetricsProfile profile) {
        final ProjectProfiles store = profile.projectStore();
        if (store != null) {
            return !store.getProject().isDisposed() && store.holds(profile);
        }
        return holds(prebuiltProfiles, profile) || holds(userProfiles, profile);
    }

    /// The profile as it is now: a prebuilt one is the same object; an IDE or a project one, the profile of the same
    /// origin and name, which a reload may have replaced; `null` if it was deleted.
    public @Nullable MetricsProfile currentVersionOf(@NotNull MetricsProfile profile) {
        if (profile.isPrebuilt()) {
            return profile;
        }
        final ProjectProfiles store = profile.projectStore();
        if (store != null) {
            return store.getProject().isDisposed() ? null : store.getProfile(profile.getName());
        }
        return userProfiles.get(profile.getName());
    }

    private static boolean holds(Map<String, MetricsProfile> profiles, MetricsProfile profile) {
        return profiles.values().stream().anyMatch(each -> each == profile);
    }

    /// Reads the profile again from its file and puts what it finds in the place of the profile: the changes made
    /// since it was saved are lost. A prebuilt profile has no file and stays as it is.
    ///
    /// @return `false` if the file cannot be read; nothing changes then
    public boolean reloadProfileFromStorage(MetricsProfile profile) {
        if (profile.isPrebuilt()) {
            return true;
        }
        final ProjectProfiles store = profile.projectStore();
        final MetricsProfile loaded;
        if (store != null) {
            loaded = store.reload(profile);
            if (loaded == null) {
                return false;
            }
        } else {
            loaded = ProfileStorage.load(profile, this);
            if (loaded == null) {
                return false;
            }
            complete(loaded);
            userProfiles.values().removeIf(each -> each == profile || each.getName().equals(loaded.getName()));
            userProfiles.put(loaded.getName(), loaded);
        }
        if (selected == profile) {
            setSelectedProfile(loaded);
        }
        publishProfileChanged(loaded.getName());
        return true;
    }

    /// Saves a copy of the selected profile under the new name and selects it.
    ///
    /// @throws IllegalArgumentException if the name cannot be a file name or a profile has it already
    public MetricsProfile duplicateSelectedProfile(String newProfileName) throws IOException {
        final MetricsProfile current = getSelectedProfile();
        if (current == null) {
            throw new IllegalStateException("There is no selected profile to copy");
        }
        return duplicateProfile(current, newProfileName);
    }

    /// Saves a copy of the profile as an IDE profile under the new name and selects it. The source is copied as it
    /// is, with the edits that are not saved yet.
    ///
    /// @throws IllegalArgumentException if the name cannot be a file name or a profile has it already
    public MetricsProfile duplicateProfile(@NotNull MetricsProfile source, String newProfileName) throws IOException {
        return duplicateProfile(source, newProfileName, null);
    }

    /// Saves a copy of the profile, of any origin, under the new name and selects it: an IDE profile, or a project
    /// profile of the given project. This is how a profile is copied between the IDE and a project, and how an
    /// imported one ([ProfileTransfer#read]) is added.
    ///
    /// @throws IllegalArgumentException if the name cannot be a file name or a profile of the same origin has it
    ///                                  already
    public MetricsProfile duplicateProfile(@NotNull MetricsProfile source, String newProfileName,
                                           @Nullable Project inProject) throws IOException {
        checkNewName(newProfileName, inProject);
        final MetricsProfile copy = new MetricsProfile(source);
        copy.setPrebuiltId(null);
        copy.setName(newProfileName);
        return add(copy, inProject);
    }

    /// Saves an IDE profile with all the metrics disabled under the name and selects it.
    ///
    /// @throws IllegalArgumentException if the name cannot be a file name or a profile has it already
    public MetricsProfile createEmptyProfile(String newProfileName) throws IOException {
        return createEmptyProfile(newProfileName, null);
    }

    /// Saves a profile with all the metrics disabled under the name, in the IDE or in the project, and selects it.
    ///
    /// @throws IllegalArgumentException if the name cannot be a file name or a profile of the same origin has it
    ///                                  already
    public MetricsProfile createEmptyProfile(String newProfileName, @Nullable Project inProject) throws IOException {
        checkNewName(newProfileName, inProject);
        final MetricsProfile profile = new MetricsProfile(newProfileName, List.of());
        complete(profile);
        return add(profile, inProject);
    }

    // Saves first: a profile that cannot be written is not created
    private MetricsProfile add(MetricsProfile profile, @Nullable Project inProject) throws IOException {
        if (inProject != null) {
            ProjectProfiles.getInstance(inProject).add(profile);
        } else {
            ProfileStorage.save(profile);
            userProfiles.put(profile.getName(), profile);
        }
        setSelectedProfile(profile);
        return profile;
    }

    private void checkNewName(String name, @Nullable Project inProject) {
        if (inProject != null && !ProjectProfiles.isAvailable(inProject)) {
            throw new IllegalArgumentException("The project cannot hold profiles: " + inProject);
        }
        if (!ProfileNames.isValid(name)) {
            throw new IllegalArgumentException("Not a valid profile name: '" + name + "'");
        }
        if (profileExists(name, inProject)) {
            throw new IllegalArgumentException("A profile named '" + name + "' exists already");
        }
    }

    /// Whether an IDE profile has this name, ignoring case: two such names would be the same file on some systems.
    public boolean profileExists(String profileName) {
        return userProfiles.keySet().stream().anyMatch(name -> name.equalsIgnoreCase(profileName));
    }

    /// Whether an IDE profile has this name or, with a project, one of its project profiles, ignoring case.
    public boolean profileExists(String profileName, @Nullable Project inProject) {
        if (inProject == null) {
            return profileExists(profileName);
        }
        return ProjectProfiles.isAvailable(inProject) && ProjectProfiles.getInstance(inProject).profileExists(profileName);
    }

    /// @return the IDE profile with exactly this name, or `null`
    public MetricsProfile getProfileByName(String profileName) {
        return userProfiles.get(profileName);
    }

    /// @param id the id of a prebuilt profile, as in [PrebuiltMetricProfile]
    /// @return the prebuilt profile with this id, or `null`
    public @Nullable MetricsProfile getPrebuiltProfile(@NotNull String id) {
        return prebuiltProfiles.get(id);
    }

    /// Reads a profile from a file in the form of the stored user profiles (`<name>.xml` in the `stau-metro-profiles`
    /// directory of the IDE configuration), as a profile apart: it is neither stored in the repository nor selected.
    /// It gets every metric that the file does not list, disabled; the settings of a metric whose provider is not
    /// loaded are kept apart, as for a stored profile. For the headless command, which takes a profile file.
    ///
    /// @return the profile, or `null` if the file cannot be read or is not a profile
    public @Nullable MetricsProfile readProfile(@NotNull File file) {
        final MetricsProfile profile = MetricsProfileXml.read(file, this);
        if (profile != null) {
            complete(profile);
        }
        return profile;
    }

    private void registerMetrics(MetricProvider provider) {
        for (Metric metric : provider.getMetrics()) {
            metrics.putIfAbsent(metric.getId(), metric);
        }
    }

    // The prebuilt profiles of the providers, merged by id: each has an instance of every metric, enabled if some
    // definition lists it
    private void applyPrebuilt(List<PrebuiltMetricProfile> definitions) {
        for (MetricsProfile profile : prebuiltProfiles.values()) {
            complete(profile);
        }
        for (PrebuiltMetricProfile definition : definitions) {
            MetricsProfile profile = prebuiltProfiles.get(definition.getId());
            if (profile == null) {
                profile = new MetricsProfile(definition.getProfileName(), List.of());
                profile.setPrebuiltId(definition.getId());
                complete(profile);
                prebuiltProfiles.put(definition.getId(), profile);
            }
            for (String metricId : definition.getMetricIds()) {
                final MetricInstance instance = profile.getMetricInstance(metricId);
                if (instance != null) {
                    instance.setEnabled(true);
                }
            }
        }
    }

    // Gives the profile the metrics it lacks: those it kept apart come back as they were, the new ones disabled
    void complete(MetricsProfile profile) {
        profile.restoreUnloadedMetrics(this);
        for (Metric metric : metrics.values()) {
            if (profile.getMetricInstance(metric) == null) {
                profile.addMetricInstance(new MetricInstance(metric));
            }
        }
    }

    /// A project closes: its profiles stop being the selection, so that they do not keep it in memory. The settings
    /// still name the profile, which the project selects again when it opens.
    void projectClosed(@NotNull ProjectProfiles store) {
        final MetricsProfile current = selected;
        if (current != null && current.projectStore() == store) {
            selected = null;
        }
    }

    /// The project profiles of the store were read again from a file that changed on disk: the selection, if it was
    /// one of them, follows its name.
    void projectProfilesReloaded(@NotNull ProjectProfiles store, @NotNull Map<String, MetricsProfile> before) {
        final MetricsProfile current = selected;
        if (current != null && current.projectStore() == store && before.get(current.getName()) == current) {
            final MetricsProfile replacement = store.getProfile(current.getName());
            if (replacement != null) {
                setSelectedProfile(replacement);
            } else {
                selected = null;
                final MetricsProfile next = getSelectedProfile(store.getProject());
                if (next != null) {
                    setSelectedProfile(next);
                }
            }
        }
    }

    // Every profile, those of the open projects included
    private List<MetricsProfile> allProfiles() {
        final List<MetricsProfile> all = new ArrayList<>(List.of(getProfiles()));
        for (Project project : ProjectManager.getInstance().getOpenProjects()) {
            final ProjectProfiles store =
                    project.isDisposed() ? null : project.getServiceIfCreated(ProjectProfiles.class);
            if (store != null) {
                all.addAll(store.loadedProfiles());
            }
        }
        return all;
    }

    private void providerAdded(MetricProvider provider) {
        registerMetrics(provider);
        applyPrebuilt(provider.getPrebuiltProfiles());
        final List<MetricsProfile> all = allProfiles();
        for (MetricsProfile profile : all) {
            complete(profile);
        }
        // the profiles the provider's own prebuilt profiles were just enabled in
        publishAll(all);
    }

    private void providerRemoved(MetricProvider provider) {
        final List<String> ids = provider.getMetrics().stream().map(Metric::getId).toList();
        ids.forEach(metrics::remove);
        final List<MetricsProfile> all = allProfiles();
        for (MetricsProfile profile : all) {
            ids.forEach(profile::removeMetricInstance);
        }
        publishAll(all);
    }

    private static void publishAll(List<MetricsProfile> profiles) {
        for (MetricsProfile profile : profiles) {
            publishProfileChanged(profile.getName());
        }
    }
}
