package stau.metro.settings;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.RoamingType;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.util.xmlb.annotations.XMap;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.PluginLanguage;
import stau.metro.profile.MetricsProfile;
import java.util.HashMap;
import java.util.Map;

/// The settings of the plugin. The interface changes them in the EDT (the layouts of the tables, above all, which it
/// keeps and changes later), and the platform saves them in a background thread. So the whole tree of settings, this
/// class, [MetricDisplaySpecification] and [MetricTableSpecification], is guarded by [#LOCK], and [#getState] returns
/// a deep copy made under it, which nobody else touches. Only [#getLanguage] is read without the lock, from any thread
/// and often, so it is volatile.
@State(name = "StauMetro", storages = @Storage(value = "stau-metro.xml", roamingType = RoamingType.DISABLED))
@Service
public final class StauMetroConfig implements PersistentStateComponent<StauMetroConfig> {

    /// The lock of the whole tree of settings. Static: the service has one instance, and the deserializer creates the
    /// layouts with their empty constructors, with no way to hand them a reference.
    static final Object LOCK = new Object();

    private StauMetroConfig() {
    }

    @XMap(propertyElementName = "layout", entryTagName = "profile", keyAttributeName = "name")
    private final Map<String, MetricDisplaySpecification> displaySpecifications = new HashMap<>();

    public String selectedProfile = "";

    public boolean prebuilt = false;

    public boolean autoscroll = false;

    public boolean groupMetricsByAspect = true;

    public boolean showOnlyWarnings = false;

    /// Whether a run measures generated code too: the files under a source root marked as generated and the files
    /// whose classes are annotated with `@Generated` (see `stau.metro.run.GeneratedCode`). Off by default.
    public boolean includeGeneratedCode = false;

    public volatile PluginLanguage language = PluginLanguage.AUTO;

    public static StauMetroConfig getInstance() {
        return ApplicationManager.getApplication().getService(StauMetroConfig.class);
    }

    public String getSelectedProfile() {
        synchronized (LOCK) {
            return selectedProfile;
        }
    }

    public void setSelectedProfile(String selectedProfile) {
        synchronized (LOCK) {
            this.selectedProfile = selectedProfile;
        }
    }

    public boolean isSelectedProfilePrebuilt() {
        synchronized (LOCK) {
            return prebuilt;
        }
    }

    public void setSelectedProfilePrebuilt(boolean prebuilt) {
        synchronized (LOCK) {
            this.prebuilt = prebuilt;
        }
    }

    public boolean isAutoscroll() {
        synchronized (LOCK) {
            return autoscroll;
        }
    }

    public void setAutoscroll(boolean autoscroll) {
        synchronized (LOCK) {
            this.autoscroll = autoscroll;
        }
    }

    public boolean isGroupMetricsByAspect() {
        synchronized (LOCK) {
            return groupMetricsByAspect;
        }
    }

    public void setGroupMetricsByAspect(boolean groupMetricsByAspect) {
        synchronized (LOCK) {
            this.groupMetricsByAspect = groupMetricsByAspect;
        }
    }

    public boolean isShowOnlyWarnings() {
        synchronized (LOCK) {
            return showOnlyWarnings;
        }
    }

    public void setShowOnlyWarnings(boolean showOnlyWarnings) {
        synchronized (LOCK) {
            this.showOnlyWarnings = showOnlyWarnings;
        }
    }

    public boolean isIncludeGeneratedCode() {
        synchronized (LOCK) {
            return includeGeneratedCode;
        }
    }

    public void setIncludeGeneratedCode(boolean includeGeneratedCode) {
        synchronized (LOCK) {
            this.includeGeneratedCode = includeGeneratedCode;
        }
    }

    @NotNull
    public PluginLanguage getLanguage() {
        return language;
    }

    public void setLanguage(@NotNull PluginLanguage language) {
        synchronized (LOCK) {
            this.language = language;
        }
    }

    public MetricDisplaySpecification getDisplaySpecification(MetricsProfile profile) {
        synchronized (LOCK) {
            return displaySpecifications.computeIfAbsent(layoutKey(profile), key -> new MetricDisplaySpecification());
        }
    }

    public void removeDisplaySpecification(MetricsProfile profile) {
        synchronized (LOCK) {
            displaySpecifications.remove(layoutKey(profile));
        }
    }

    @Override
    public StauMetroConfig getState() {
        synchronized (LOCK) {
            final StauMetroConfig copy = new StauMetroConfig();
            copy.copyFrom(this);
            return copy;
        }
    }

    @Override
    public void loadState(@NotNull StauMetroConfig state) {
        synchronized (LOCK) {
            copyFrom(state);
        }
    }

    // The caller holds the lock; the layouts are copied, so this state shares nothing with the other one
    private void copyFrom(StauMetroConfig state) {
        selectedProfile = state.selectedProfile;
        prebuilt = state.prebuilt;
        autoscroll = state.autoscroll;
        groupMetricsByAspect = state.groupMetricsByAspect;
        showOnlyWarnings = state.showOnlyWarnings;
        includeGeneratedCode = state.includeGeneratedCode;
        // a value this version does not know (a newer one, a hand-edited file) is deserialized as null
        language = state.language != null ? state.language : PluginLanguage.AUTO;
        if (state != this) {
            displaySpecifications.clear();
            state.displaySpecifications.forEach((name, layout) -> displaySpecifications.put(name, layout.copy()));
        }
    }

    // A prebuilt profile is found by its id, not by its name, which follows the language of the plugin
    private static String layoutKey(MetricsProfile profile) {
        final String prebuiltId = profile.getPrebuiltId();
        return prebuiltId != null ? prebuiltId : profile.getName();
    }
}
