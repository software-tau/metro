package stau.metro.ui.profile;

import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;

import java.io.IOException;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the profile dialog remembers while it is open: the profiles edited since they were last saved, the state each
 * one had then (what Cancel restores when the file cannot be read) and the profile selected when the dialog opened,
 * or when Apply last succeeded (what Cancel selects again). No Swing: the dialog asks and shows the answers.
 */
final class ProfileEditSession {

    record SaveFailure(@NotNull MetricsProfile profile, @NotNull IOException cause) {
    }

    private final MetricsProfileRepository repository;
    private final @Nullable Project project;
    private @Nullable MetricsProfile initialSelection;
    // Identity, in the order of the first edit, so that saving and restoring are deterministic
    private final List<MetricsProfile> modified = new ArrayList<>();
    // The metric instances of each user profile as last saved (or as found when the session began or the profile was
    // created)
    private final Map<MetricsProfile, List<MetricInstance>> lastSaved = new IdentityHashMap<>();

    ProfileEditSession(@NotNull MetricsProfileRepository repository) {
        this(repository, null);
    }

    /** @param project the project of the dialog, whose project profiles it edits too */
    ProfileEditSession(@NotNull MetricsProfileRepository repository, @Nullable Project project) {
        this.repository = repository;
        this.project = project;
        initialSelection = repository.getSelectedProfile(project);
        for (MetricsProfile stored : repository.getProfiles(project)) {
            rememberSaved(stored);
        }
    }

    void markModified(@Nullable MetricsProfile profile) {
        if (profile != null && !isModified(profile)) {
            modified.add(profile);
        }
    }

    boolean hasModifications() {
        return !modified.isEmpty();
    }

    /** Saves every modified profile in order; stops at the first one that cannot be written and returns it. */
    @Nullable SaveFailure saveModified() {
        for (MetricsProfile profile : modifiedProfiles()) {
            try {
                MetricsProfileRepository.persistProfile(profile);
                rememberSaved(profile);
                forget(profile);
            } catch (IOException e) {
                return new SaveFailure(profile, e);
            }
        }
        return null;
    }

    void profileCreated(@NotNull MetricsProfile profile) {
        rememberSaved(profile);
    }

    void profileDeleted(@NotNull MetricsProfile profile) {
        forget(profile);
        lastSaved.remove(profile);
    }

    /** Apply succeeded: the profile selected now is what Cancel selects again. */
    void applied() {
        initialSelection = repository.getSelectedProfile(project);
    }

    List<MetricsProfile> modifiedProfiles() {
        return new ArrayList<>(modified);
    }

    /**
     * Puts every modified profile back as it was last saved, from its file or, when that cannot be read, from the
     * copy kept here, and selects the initial profile again.
     */
    void revert() {
        for (MetricsProfile profile : modified) {
            if (!repository.reloadProfileFromStorage(profile)) {
                final List<MetricInstance> saved = lastSaved.get(profile);
                if (saved != null) {
                    profile.copyFrom(saved);
                    MetricsProfileRepository.publishProfileChanged(profile.getName());
                }
            }
        }
        modified.clear();
        restoreInitialSelection();
    }

    /**
     * The profile as it was last saved, without the edits made since: a new profile, apart from the given one. A
     * profile the session does not remember (a prebuilt one, which is not edited) is copied as it is.
     */
    @NotNull MetricsProfile savedVersionOf(@NotNull MetricsProfile profile) {
        final MetricsProfile saved = new MetricsProfile(profile);
        final List<MetricInstance> instances = lastSaved.get(profile);
        if (instances != null) {
            saved.copyFrom(instances);
        }
        return saved;
    }

    /** The profile, other than the one shown, that owns this instance; every invalid entry is in a modified one. */
    @Nullable String otherOwnerOf(@NotNull MetricInstance instance, @Nullable MetricsProfile shown) {
        for (MetricsProfile profile : modified) {
            if (profile != shown && profile.getMetricInstance(instance.getMetric()) == instance) {
                return profile.getName();
            }
        }
        return null;
    }

    private boolean isModified(MetricsProfile profile) {
        for (MetricsProfile each : modified) {
            if (each == profile) {
                return true;
            }
        }
        return false;
    }

    private void forget(MetricsProfile profile) {
        modified.removeIf(each -> each == profile);
    }

    private void rememberSaved(MetricsProfile saved) {
        if (!saved.isPrebuilt()) {
            lastSaved.put(saved, saved.getMetricInstances().stream()
                    .<MetricInstance>map(MetricInstance::new).toList());
        }
    }

    private void restoreInitialSelection() {
        if (initialSelection == null) {
            return;
        }
        if (initialSelection.isPrebuilt()) {
            repository.setSelectedProfile(initialSelection);
            return;
        }
        final MetricsProfile stored = repository.currentVersionOf(initialSelection);
        if (stored != null) {
            repository.setSelectedProfile(stored);
        }
    }
}
