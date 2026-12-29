package stau.metro.settings;

import com.intellij.ide.SaveAndSyncHandler;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import org.jdom.Attribute;
import org.jdom.Element;
import org.jetbrains.annotations.NonNls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/// The measurement options that a project shares ([RunSettings]) and its list of code that is not measured
/// ([ExcludedCode]): stored by the platform in `.idea/stau-metro-run.xml` (in the `.ipr` of a file-based project), so
/// that everyone who opens the project, and a CI job that checks it out, measures the same files, whatever the options
/// of each IDE. The platform reads the file again when it changes on disk (a pull, a checkout).
///
/// The list is always of the project, as its paths are: it does not depend on whether the project shares the options,
/// and an IDE has none of its own.
///
/// The file is meant to be versioned and reviewed in diffs: written here, it holds the list, sorted, and the four
/// options, sorted by name, so that it shows every value that applies.
///
/// ```xml
/// <component name="StauMetroRun" formatVersion="1">
///   <exclude pattern="**/generated" />
///   <exclude pattern="src/legacy" />
///   <option name="includeGeneratedCode" value="false" />
///   <option name="measureGradleScripts" value="false" />
///   <option name="measureKotlinScripts" value="true" />
///   <option name="measureOtherKotlinPlatforms" value="false" />
/// </component>
/// ```
///
/// The `formatVersion` is that of the options, so a file with only the list has none. The versions before the list
/// (0.1.6 and earlier) never measure less than the file says: they read the options, and take a file without them for
/// one that shares none; they measure the code of the list too, warn of what they do not know in the log and in the
/// output of the command, and keep the file as it is. With a `formatVersion` and no options, they would take the four
/// options as off.
///
/// The file is only written when the options are changed here ([#setShared]); until then the platform gets back what it
/// read, so that saving the project (the autosave of the IDE, the CI command when it closes the project) never
/// rewrites a file written by hand, which would leave a checkout dirty. A file that this version does not read
/// exactly (a newer format, an unknown option or value, content that is not options) is never written or deleted:
/// it is [#isReadOnly], and the settings page leaves it to be edited by hand. Nor is one that cannot be read at all, as
/// with a merge conflict, which is not taken for a missing one ([SharedFile]): what it had before goes on applying.
///
/// The options and the list are changed in the EDT; [#getShared] and [#getExcluded] may be called from any thread. Each
/// change, here or on disk, of the options that apply to the project ([RunSettings#effective]) or of the list is told
/// on [RunSettingsListener#TOPIC].
@Service(Service.Level.PROJECT)
@State(name = ProjectRunSettings.COMPONENT_NAME, storages = @Storage(ProjectRunSettings.FILE_NAME))
public final class ProjectRunSettings implements PersistentStateComponent<Element>, Disposable {

    /// The file in `.idea/` that holds the options.
    public static final @NonNls String FILE_NAME = "stau-metro-run.xml";
    /// The name of the component in the file.
    public static final @NonNls String COMPONENT_NAME = "StauMetroRun";

    /// The version of the format of the file.
    public static final int FORMAT_VERSION = 1;

    static final @NonNls String FORMAT_VERSION_ATTRIBUTE = "formatVersion";
    static final @NonNls String OPTION = "option";
    static final @NonNls String NAME = "name";
    static final @NonNls String VALUE = "value";
    static final @NonNls String EXCLUDE = "exclude";
    static final @NonNls String PATTERN = "pattern";
    static final @NonNls String INCLUDE_GENERATED_CODE = "includeGeneratedCode";
    static final @NonNls String MEASURE_KOTLIN_SCRIPTS = "measureKotlinScripts";
    static final @NonNls String MEASURE_GRADLE_SCRIPTS = "measureGradleScripts";
    static final @NonNls String MEASURE_OTHER_KOTLIN_PLATFORMS = "measureOtherKotlinPlatforms";

    private static final Logger LOG = Logger.getInstance(ProjectRunSettings.class);

    /// The options and the list read from a state, and whether they say all it says.
    ///
    /// @param settings the options shared; `null` when the project shares none (a state without options) or the state
    ///                 cannot be read as options
    /// @param excluded the list of code that is not measured
    /// @param exact    whether this version read the state whole: writing them back would say the same. Not so for a
    ///                 newer format, an unknown option or value, or content that is neither options nor the list
    record Reading(@Nullable RunSettings settings, @NotNull ExcludedCode excluded, boolean exact) {
    }

    private final Project project;
    private final SharedFile file;
    private final Object lock = new Object();
    // Guarded by the lock: the options shared, null while the project shares none
    private @Nullable RunSettings shared = null;
    // Guarded by the lock
    private @NotNull ExcludedCode excluded = ExcludedCode.NONE;
    // Guarded by the lock: the state as read from the file, which the platform gets back until something changes
    // here; null without a file or once they changed
    private @Nullable Element loaded = null;
    // Guarded by the lock: whether the file was not read exactly, so that it is never written or deleted
    private boolean readOnly = false;
    // Guarded by the lock: whether a state was read once; a later one is a change on disk
    private boolean read = false;

    public ProjectRunSettings(@NotNull Project project) {
        this.project = project;
        file = new SharedFile(project, FILE_NAME, COMPONENT_NAME, "shared.file.without.run", new SharedFile.Store() {
            @Override
            public void loadState(@NotNull Element state) {
                ProjectRunSettings.this.loadState(state);
            }

            @Override
            public void readabilityChanged() {
                publish();
            }
        }, this);
    }

    @Override
    public void dispose() {
        // only the parent of what follows the file
    }

    public static @NotNull ProjectRunSettings getInstance(@NotNull Project project) {
        return project.getService(ProjectRunSettings.class);
    }

    /// Whether the project can share its options: not the default project, which is only a template.
    public static boolean isAvailable(@Nullable Project project) {
        return project != null && !project.isDefault() && !project.isDisposed();
    }

    /// @return the options the project shares; `null` if it does not, or cannot ([#isAvailable])
    public static @Nullable RunSettings sharedOf(@Nullable Project project) {
        return isAvailable(project) ? getInstance(project).getShared() : null;
    }

    /// @return the options the project shares, `null` if it does not
    public @Nullable RunSettings getShared() {
        synchronized (lock) {
            return shared;
        }
    }

    /// @return the code of the project that is not measured
    public @NotNull ExcludedCode getExcluded() {
        synchronized (lock) {
            return excluded;
        }
    }

    /// Whether the file is one this version did not read exactly ([Reading#exact]), or not at all
    /// ([SharedFile#isDamaged]): it is kept as it is, and the options and the list can only be changed by editing it.
    public boolean isReadOnly() {
        if (file.isDamaged()) {
            return true;
        }
        synchronized (lock) {
            return readOnly;
        }
    }

    /// The file, which tells whether it can be read.
    public @NotNull SharedFile getFile() {
        return file;
    }

    /// Shares the options with the project, or stops sharing them; the list stays. See [#change].
    ///
    /// @param settings the options to share; `null` to stop sharing
    public void setShared(@Nullable RunSettings settings) {
        change(settings, getExcluded());
    }

    /// Changes the code of the project that is not measured; whether it shares its options, and which, stays. See
    /// [#change].
    public void setExcluded(@NotNull ExcludedCode excluded) {
        change(getShared(), excluded);
    }

    /// Changes the options that the project shares and its list, and asks the platform to save the project soon, which
    /// writes the file, or deletes it when there is nothing to write. Nothing changes for a file that is [#isReadOnly].
    void change(@Nullable RunSettings settings, @NotNull ExcludedCode list) {
        final boolean changed;
        if (!file.checkReadable()) {
            LOG.warn("The measurement settings of " + project + " are not changed: " + FILE_NAME + " cannot be read");
            return;
        }
        synchronized (lock) {
            if (readOnly) {
                LOG.warn("The measurement settings of " + project + " are not changed: " + FILE_NAME
                        + " was not read exactly by this version of Stau Metro, so it is kept as it is");
                return;
            }
            if (Objects.equals(settings, shared) && list.equals(excluded)) {
                return;
            }
            changed = !effective(settings).equals(effective(shared)) || !list.equals(excluded);
            shared = settings;
            excluded = list;
            loaded = null;
        }
        // A test saves the project when it wants to look at the file
        if (!project.isDefault() && !ApplicationManager.getApplication().isUnitTestMode()) {
            SaveAndSyncHandler.getInstance().scheduleProjectSave(project);
        }
        if (changed) {
            publish();
        }
    }

    /// What the file read had, as it was, until the options or the list change here; then both, empty when the project
    /// has neither, so that the platform deletes the file.
    @Override
    public @NotNull Element getState() {
        final Element state;
        synchronized (lock) {
            state = loaded != null ? loaded.clone() : write(shared, excluded);
        }
        return file.toSave(state);
    }

    /// Takes the options and the list of the file and keeps the state, to give it back as it is. When the options that
    /// apply or the list change after the first reading (the file changed on disk), the listeners are told. While the
    /// file cannot be read, those of before stay.
    @Override
    public void loadState(@NotNull Element state) {
        if (!file.accept(state, () -> take(state))) {
            synchronized (lock) {
                read = true;
            }
        }
    }

    private void take(@NotNull Element state) {
        final Reading reading = read(state, project.toString());
        final boolean changed;
        synchronized (lock) {
            changed = read && (!effective(reading.settings()).equals(effective(shared))
                    || !reading.excluded().equals(excluded));
            shared = reading.settings();
            excluded = reading.excluded();
            loaded = isEmpty(state) ? null : state.clone();
            readOnly = !reading.exact();
            read = true;
        }
        if (changed) {
            publish();
        }
    }

    @Override
    public void noStateLoaded() {
        loadState(new Element("state"));
    }

    // The options that apply to the project while it shares these: those of the IDE when it shares none
    private static @NotNull RunSettings effective(@Nullable RunSettings shared) {
        return shared != null ? shared : RunSettings.ide();
    }

    private void publish() {
        if (!project.isDisposed()) {
            project.getMessageBus().syncPublisher(RunSettingsListener.TOPIC).runSettingsChanged();
        }
    }

    /// @param settings the options to share; `null` when the project does not share them
    /// @param excluded the code that is not measured
    /// @return the state of the component: empty without either, so that the platform deletes the file
    static @NotNull Element write(@Nullable RunSettings settings, @NotNull ExcludedCode excluded) {
        final Element state = new Element("state");
        excluded.patterns().forEach(pattern -> state.addContent(
                new Element(EXCLUDE).setAttribute(PATTERN, pattern)));
        if (settings == null) {
            return state;
        }
        state.setAttribute(FORMAT_VERSION_ATTRIBUTE, String.valueOf(FORMAT_VERSION));
        // sorted by name, whatever the order of the record
        final Map<String, Boolean> options = new TreeMap<>();
        options.put(INCLUDE_GENERATED_CODE, settings.includeGeneratedCode());
        options.put(MEASURE_KOTLIN_SCRIPTS, settings.measureKotlinScripts());
        options.put(MEASURE_GRADLE_SCRIPTS, settings.measureGradleScripts());
        options.put(MEASURE_OTHER_KOTLIN_PLATFORMS, settings.measureOtherKotlinPlatforms());
        options.forEach((name, value) -> state.addContent(
                new Element(OPTION).setAttribute(NAME, name).setAttribute(VALUE, String.valueOf(value))));
        return state;
    }

    /// Reads the options and the list of the state of the component; an empty state (no file) has neither. An option
    /// that the state leaves out is off, its default, not the value of the IDE: the file alone decides what is
    /// measured. A value other than `true` or `false` is off too, and an option this version does not know is left out;
    /// a newer format is read as far as it can be. A state with neither options nor a format is not read as options: the
    /// project shares none, and it may have only the list. An option given twice keeps its last value, and an attribute
    /// or an element this version does not know is left out. All of those are logged, and make the reading not exact, so
    /// that the file is never written back without them. A text of the list that is not a pattern is read as it is
    /// ([ExcludedCode#invalid]).
    ///
    /// @param origin what the state comes from, for the log
    static @NotNull Reading read(@NotNull Element state, @NotNull String origin) {
        if (isEmpty(state)) {
            return new Reading(null, ExcludedCode.NONE, true);
        }
        final List<String> problems = new ArrayList<>();
        final String version = state.getAttributeValue(FORMAT_VERSION_ATTRIBUTE);
        final List<Element> optionElements = state.getChildren(OPTION);
        final List<Element> excludeElements = state.getChildren(EXCLUDE);
        if (version == null && optionElements.isEmpty() && excludeElements.isEmpty()) {
            LOG.warn("The measurement settings of " + origin + " hold neither options nor a format version; they "
                    + "are not read, and the file is kept as it is");
            return new Reading(null, ExcludedCode.NONE, false);
        }
        if (version != null && !String.valueOf(FORMAT_VERSION).equals(version.strip())) {
            problems.add("format version " + version + "; this version of Stau Metro reads version " + FORMAT_VERSION
                    + ", as far as it can");
        }
        if (state.getChildren().size() != optionElements.size() + excludeElements.size()) {
            problems.add("elements other than options and excluded paths, which are left out");
        }
        unknownAttributes(state, List.of(NAME, FORMAT_VERSION_ATTRIBUTE), "the component", problems);
        final ExcludedCode excluded = readExcluded(excludeElements, problems);
        final Map<String, Boolean> options = new TreeMap<>();
        for (Element option : optionElements) {
            final String name = option.getAttributeValue(NAME);
            final String value = option.getAttributeValue(VALUE);
            unknownAttributes(option, List.of(NAME, VALUE), "option " + name, problems);
            if (name == null || !isKnown(name)) {
                problems.add("option " + name + ", which is not known and is left out");
                continue;
            }
            if (options.containsKey(name)) {
                problems.add("option " + name + " more than once, which keeps the last value");
            }
            final String text = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
            if (!text.equals("true") && !text.equals("false")) {
                problems.add("option " + name + " with value " + value + ", which is neither true nor false and is "
                        + "taken as false");
            }
            options.put(name, text.equals("true"));
        }
        for (String problem : problems) {
            LOG.warn("The measurement settings of " + origin + " have " + problem + "; the file is kept as it is");
        }
        if (version == null && optionElements.isEmpty()) {
            return new Reading(null, excluded, problems.isEmpty());
        }
        final RunSettings defaults = RunSettings.DEFAULT;
        return new Reading(new RunSettings(
                options.getOrDefault(INCLUDE_GENERATED_CODE, defaults.includeGeneratedCode()),
                options.getOrDefault(MEASURE_KOTLIN_SCRIPTS, defaults.measureKotlinScripts()),
                options.getOrDefault(MEASURE_GRADLE_SCRIPTS, defaults.measureGradleScripts()),
                options.getOrDefault(MEASURE_OTHER_KOTLIN_PLATFORMS, defaults.measureOtherKotlinPlatforms())),
                excluded, problems.isEmpty());
    }

    private static @NotNull ExcludedCode readExcluded(@NotNull List<Element> elements, @NotNull List<String> problems) {
        final List<String> patterns = new ArrayList<>();
        for (Element element : elements) {
            final String pattern = element.getAttributeValue(PATTERN);
            unknownAttributes(element, List.of(PATTERN), "excluded path " + pattern, problems);
            if (pattern == null) {
                problems.add("an excluded path without a pattern, which is left out");
            } else {
                patterns.add(pattern);
            }
        }
        return ExcludedCode.of(patterns);
    }

    private static void unknownAttributes(@NotNull Element element, @NotNull List<String> known, @NotNull String what,
                                          @NotNull List<String> problems) {
        element.getAttributes().stream().map(Attribute::getName).filter(name -> !known.contains(name)).forEach(
                name -> problems.add("attribute " + name + " on " + what + ", which is not known and is left out"));
    }

    // No attribute but the name of the component, which the platform may leave on it, and no child
    private static boolean isEmpty(@NotNull Element state) {
        return state.getChildren().isEmpty() && state.getAttributes().stream()
                .allMatch(attribute -> attribute.getName().equals(NAME));
    }

    private static boolean isKnown(@NotNull String name) {
        return name.equals(INCLUDE_GENERATED_CODE) || name.equals(MEASURE_KOTLIN_SCRIPTS)
                || name.equals(MEASURE_GRADLE_SCRIPTS) || name.equals(MEASURE_OTHER_KOTLIN_PLATFORMS);
    }
}
