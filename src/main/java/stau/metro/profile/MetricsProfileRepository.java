package stau.metro.profile;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.extensions.ExtensionPointListener;
import com.intellij.openapi.extensions.PluginDescriptor;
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
/// they define, the user profiles stored in files, and which of them is selected. It follows the providers that come
/// and go: the profiles gain the metrics of a provider that is loaded and keep the settings of one that is
/// unloaded.
///
/// The profiles are for the EDT; the metrics may be asked for from any thread. The editor (`stau.metro.editor`)
/// looks profiles up from the threads of highlighting, as a run reads its profile from its own thread: only the
/// lookups [#getSelectedProfile], [#getProfileByName] and [#getPrebuiltProfile], never an iteration.
@Service(Service.Level.APP)
public final class MetricsProfileRepository implements MetricRepository {

    /// Published on the application message bus with the name of a stored profile that was saved or reloaded, or
    /// whose metrics changed because a provider came or went.
    public static final Topic<ProfileChangeListener> PROFILE_CHANGED =
            new Topic<>("Stau Metro profile changed", ProfileChangeListener.class);

    /// Published on the application message bus with the profile that [#setSelectedProfile] selects, when it is not
    /// the one selected before.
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

    /// Writes the profile to its file and tells the listeners of [#PROFILE_CHANGED].
    ///
    /// @throws IllegalArgumentException if the profile is a prebuilt one, which is read-only
    public static void persistProfile(MetricsProfile profile) throws IOException {
        if (profile.isPrebuilt()) {
            throw new IllegalArgumentException("The prebuilt profile '" + profile.getName() + "' is read-only");
        }
        ProfileStorage.save(profile);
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

    @Override
    @Nullable
    public Metric getMetric(String id) {
        return metrics.get(id);
    }

    /// The prebuilt profiles in the order of [PrebuiltMetricProfile#DISPLAY_ORDER], then the user profiles by name.
    public MetricsProfile[] getProfiles() {
        final List<MetricsProfile> profiles = new ArrayList<>(prebuiltProfiles.values());
        profiles.sort(Comparator.comparingInt(profile -> PrebuiltMetricProfile.displayRank(profile.getPrebuiltId())));
        profiles.addAll(userProfiles.values().stream().sorted(Comparator.comparing(MetricsProfile::getName)).toList());
        return profiles.toArray(MetricsProfile.EMPTY_ARRAY);
    }

    @Nullable
    public MetricsProfile getSelectedProfile() {
        if (selected == null && !(prebuiltProfiles.isEmpty() && userProfiles.isEmpty())) {
            final StauMetroConfig config = StauMetroConfig.getInstance();
            selected = chooseInitialProfile(config.getSelectedProfile(), config.isSelectedProfilePrebuilt(),
                    userProfiles, prebuiltProfiles);
        }
        return selected;
    }

    /// Selects the profile and remembers the choice in the settings: a prebuilt profile by its id, a user one by
    /// its name. If it was not the selected profile, tells the listeners of [#PROFILE_SELECTED].
    public void setSelectedProfile(MetricsProfile profile) {
        final MetricsProfile previous = selected;
        selected = profile;
        if (profile != null) {
            final StauMetroConfig config = StauMetroConfig.getInstance();
            config.setSelectedProfilePrebuilt(profile.isPrebuilt());
            config.setSelectedProfile(profile.isPrebuilt() ? profile.getPrebuiltId() : profile.getName());
            if (profile != previous) {
                ApplicationManager.getApplication().getMessageBus().syncPublisher(PROFILE_SELECTED)
                        .profileSelected(profile);
            }
        }
    }

    /// Deletes the file of the profile and forgets it. If the file cannot be deleted the profile stays.
    public void deleteProfile(MetricsProfile profile) throws IOException {
        if (profile.isPrebuilt()) {
            return;
        }
        ProfileStorage.delete(profile);
        userProfiles.values().removeIf(each -> each == profile || each.getName().equals(profile.getName()));
        StauMetroConfig.getInstance().removeDisplaySpecification(profile);
        if (selected == profile || selected != null && !selected.isPrebuilt()
                && selected.getName().equals(profile.getName())) {
            selected = null;
            final MetricsProfile next = getSelectedProfile();
            if (next != null) {
                // the settings no longer name the deleted profile
                setSelectedProfile(next);
            }
        }
    }

    /// Whether the repository holds this very profile, as a prebuilt or a user one.
    public boolean isStored(@NotNull MetricsProfile profile) {
        return holds(prebuiltProfiles, profile) || holds(userProfiles, profile);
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
        final MetricsProfile loaded = ProfileStorage.load(profile, this);
        if (loaded == null) {
            return false;
        }
        complete(loaded);
        userProfiles.values().removeIf(each -> each == profile || each.getName().equals(loaded.getName()));
        userProfiles.put(loaded.getName(), loaded);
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

    /// Saves a copy of the profile under the new name and selects it. The source is copied as it is: to copy a
    /// profile as it was saved, pass that version (the profile dialog does).
    ///
    /// @throws IllegalArgumentException if the name cannot be a file name or a profile has it already
    public MetricsProfile duplicateProfile(@NotNull MetricsProfile source, String newProfileName) throws IOException {
        checkNewName(newProfileName);
        final MetricsProfile copy = new MetricsProfile(source);
        copy.setPrebuiltId(null);
        copy.setName(newProfileName);
        return add(copy);
    }

    /// Saves a profile with all the metrics disabled under the name and selects it.
    ///
    /// @throws IllegalArgumentException if the name cannot be a file name or a profile has it already
    public MetricsProfile createEmptyProfile(String newProfileName) throws IOException {
        checkNewName(newProfileName);
        final MetricsProfile profile = new MetricsProfile(newProfileName, List.of());
        complete(profile);
        return add(profile);
    }

    // Saves first: a profile that cannot be written is not created
    private MetricsProfile add(MetricsProfile profile) throws IOException {
        ProfileStorage.save(profile);
        userProfiles.put(profile.getName(), profile);
        setSelectedProfile(profile);
        return profile;
    }

    private void checkNewName(String name) {
        if (!ProfileNames.isValid(name)) {
            throw new IllegalArgumentException("Not a valid profile name: '" + name + "'");
        }
        if (profileExists(name)) {
            throw new IllegalArgumentException("A profile named '" + name + "' exists already");
        }
    }

    /// Whether a user profile has this name, ignoring case: two such names would be the same file on some systems.
    public boolean profileExists(String profileName) {
        return userProfiles.keySet().stream().anyMatch(name -> name.equalsIgnoreCase(profileName));
    }

    /// @return the user profile with exactly this name, or `null`
    public MetricsProfile getProfileByName(String profileName) {
        return userProfiles.get(profileName);
    }

    /// @param id the id of a prebuilt profile, as in [PrebuiltMetricProfile]
    /// @return the prebuilt profile with this id, or `null`
    public @Nullable MetricsProfile getPrebuiltProfile(@NotNull String id) {
        return prebuiltProfiles.get(id);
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
    private void complete(MetricsProfile profile) {
        profile.restoreUnloadedMetrics(this);
        for (Metric metric : metrics.values()) {
            if (profile.getMetricInstance(metric) == null) {
                profile.addMetricInstance(new MetricInstance(metric));
            }
        }
    }

    private void providerAdded(MetricProvider provider) {
        registerMetrics(provider);
        applyPrebuilt(provider.getPrebuiltProfiles());
        final List<MetricsProfile> all = List.of(getProfiles());
        for (MetricsProfile profile : all) {
            complete(profile);
        }
        // the profiles the provider's own prebuilt profiles were just enabled in
        publishAll(all);
    }

    private void providerRemoved(MetricProvider provider) {
        final List<String> ids = provider.getMetrics().stream().map(Metric::getId).toList();
        ids.forEach(metrics::remove);
        final List<MetricsProfile> all = List.of(getProfiles());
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
