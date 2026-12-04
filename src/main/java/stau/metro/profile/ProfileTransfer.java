package stau.metro.profile;

import com.intellij.openapi.util.JDOMUtil;
import org.jdom.Element;
import org.jdom.JDOMException;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Path;

/// Export of a profile to a file, and import of one, to move a profile between machines or projects. The file has one
/// `METRICS_PROFILE` element, as the project profiles have ([ProjectProfiles]), with the version of its format in a
/// `formatVersion` attribute:
///
/// ```xml
/// <METRICS_PROFILE name="Team" formatVersion="1">
///   <METRIC metricId="method.cc" enabled="true" warnAbove="10.0" />
/// </METRICS_PROFILE>
/// ```
///
/// Import also takes the file of an IDE profile, from the `stau-metro-profiles` directory of an IDE configuration,
/// which has no version.
public final class ProfileTransfer {

    /// The file cannot be imported. The message is for people, in the language of the plugin.
    public static final class ImportException extends Exception {

        private final Reason reason;
        private final int version;

        ImportException(@NotNull Reason reason, int version, Throwable cause) {
            super(reason + (version > 0 ? " " + version : ""), cause);
            this.reason = reason;
            this.version = version;
        }

        public @NotNull Reason reason() {
            return reason;
        }

        /// The format version of the file, for [Reason#NEWER_FORMAT].
        public int version() {
            return version;
        }
    }

    public enum Reason {
        /// The file cannot be read, or is not XML.
        UNREADABLE,
        /// The file is XML, but not a profile.
        NOT_A_PROFILE,
        /// A newer version of Stau Metro wrote the file.
        NEWER_FORMAT
    }

    private ProfileTransfer() {
    }

    /// Writes the profile, of any origin, to the file, under the name it is shown with.
    public static void export(@NotNull MetricsProfile profile, @NotNull Path file) throws IOException {
        final Element root = MetricsProfileXml.compactElement(profile, profile.getName());
        root.setAttribute(ProjectProfiles.FORMAT_VERSION_ATTRIBUTE, String.valueOf(ProjectProfiles.FORMAT_VERSION));
        AtomicFileWrite.writeAtomically(file, temp -> JDOMUtil.write(root, temp));
    }

    /// The profile of the file, under the name in the file: an IDE profile that is not stored yet, with the metrics
    /// the repository does not know kept apart and every other metric of the repository, disabled.
    public static @NotNull MetricsProfile read(@NotNull Path file, @NotNull MetricsProfileRepository repository)
            throws ImportException {
        final Element root;
        try {
            root = JDOMUtil.load(file);
        } catch (JDOMException | IOException e) {
            throw new ImportException(Reason.UNREADABLE, 0, e);
        }
        final String version = root.getAttributeValue(ProjectProfiles.FORMAT_VERSION_ATTRIBUTE);
        if (version != null) {
            final int parsed = parseVersion(version);
            if (parsed <= 0) {
                throw new ImportException(Reason.NOT_A_PROFILE, 0, null);
            }
            if (parsed > ProjectProfiles.FORMAT_VERSION) {
                throw new ImportException(Reason.NEWER_FORMAT, parsed, null);
            }
        }
        final MetricsProfile profile = MetricsProfileXml.read(root, repository);
        if (profile == null) {
            throw new ImportException(Reason.NOT_A_PROFILE, 0, null);
        }
        repository.complete(profile);
        return profile;
    }

    /// The format version written in the attribute, or `-1` if it is not a positive number.
    static int parseVersion(@NotNull String value) {
        try {
            final int version = Integer.parseInt(value.trim());
            return version > 0 ? version : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
