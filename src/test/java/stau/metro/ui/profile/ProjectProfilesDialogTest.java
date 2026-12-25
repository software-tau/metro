package stau.metro.ui.profile;

import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricInstance;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProfileOrigin;
import stau.metro.profile.ProjectProfiles;
import stau.metro.profile.Side;
import stau.metro.profile.ThresholdLevel;
import stau.metro.profile.ThresholdSetting;
import stau.metro.settings.SharedFiles;
import stau.metro.ui.WrappingLabel;

import javax.swing.*;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/// The profile dialog with the profiles of its project: copying a profile into the project, a blank project profile,
/// and the export and import of a profile.
public class ProjectProfilesDialogTest extends ConfigurationDialogTestCase {

    private Path directory;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        directory = Files.createTempDirectory("profile-dialog");
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            TestDialogManager.setTestInputDialog(null);
            for (MetricsProfile profile : ProjectProfiles.getInstance(getProject()).getProfiles()) {
                repository.deleteProfile(profile);
            }
            FileUtil.delete(directory.toFile());
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private List<MetricsProfile> listed() {
        final ComboBoxModel<MetricsProfile> model = dialog.profilesDropdown().getModel();
        final List<MetricsProfile> profiles = new ArrayList<>();
        for (int i = 0; i < model.getSize(); i++) {
            profiles.add(model.getElementAt(i));
        }
        return profiles;
    }

    private void setWarning(MetricsProfile profile, double value) throws IOException {
        final MetricInstance instance = profile.getMetricInstance(CYCLOMATIC);
        instance.setEnabled(true);
        instance.setThreshold(Side.ABOVE, ThresholdLevel.WARNING, new ThresholdSetting.Custom(value));
        MetricsProfileRepository.persistProfile(profile);
        // A dialog remembers the profiles as they were saved when it opened
        Disposer.dispose(dialog.getDisposable());
        dialog = new MetricsConfigurationDialog(getProject(), repository);
    }

    // The IDE profile shown is copied into the project under the same name: two profiles the list tells apart
    public void testTheProfileShownIsCopiedIntoTheProject() throws IOException {
        setWarning(copy, 8);
        dialog.profilesDropdown().setSelectedItem(copy);
        TestDialogManager.setTestInputDialog(message -> copy.getName());

        dialog.clickCopyProfileIntoProject();

        final MetricsProfile shared = ProjectProfiles.getInstance(getProject()).getProfile(copy.getName());
        assertNotNull(shared);
        assertEquals(ProfileOrigin.PROJECT, shared.getOrigin());
        assertSame(shared, dialog.profilesDropdown().getSelectedItem());
        assertTrue(listed().contains(copy));
        assertTrue(listed().contains(shared));
        assertEquals(new ThresholdSetting.Custom(8),
                shared.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
        assertSame(copy, repository.getProfileByName(copy.getName()));
        assertTrue(dialog.deleteButton().isEnabled());
    }

    public void testABlankProfileIsCreatedInTheProject() {
        TestDialogManager.setTestInputDialog(message -> "dialog test blank");

        dialog.clickBlankProfileInProject();

        final MetricsProfile blank = ProjectProfiles.getInstance(getProject()).getProfile("dialog test blank");
        assertNotNull(blank);
        assertTrue(blank.getMetricInstances().stream().noneMatch(MetricInstance::isEnabled));
        assertSame(blank, repository.getSelectedProfile(getProject()));
    }

    // Exported from the IDE profile, imported into the project: the thresholds go with it
    public void testAnExportedProfileIsImportedIntoTheProject() throws IOException {
        setWarning(copy, 6);
        final Path file = directory.resolve("exported.xml");

        dialog.exportProfile(copy, file);
        TestDialogManager.setTestInputDialog(message -> "dialog test imported");
        dialog.importProfile(file, getProject());

        assertTrue(Files.readString(file).contains("formatVersion=\"1\""));
        final MetricsProfile imported = ProjectProfiles.getInstance(getProject()).getProfile("dialog test imported");
        assertNotNull(imported);
        assertSame(imported, dialog.profilesDropdown().getSelectedItem());
        assertEquals(new ThresholdSetting.Custom(6),
                imported.getMetricInstance(CYCLOMATIC).getThreshold(Side.ABOVE, ThresholdLevel.WARNING));
    }

    // The file has what is seen, as a copy has
    public void testThePendingEditsAreExported() throws IOException {
        setWarning(copy, 6);
        copy.getMetricInstance(CYCLOMATIC).setThreshold(Side.ABOVE, ThresholdLevel.WARNING,
                new ThresholdSetting.Custom(99));
        dialog.profilesDropdown().setSelectedItem(copy);
        final Path file = directory.resolve("pending.xml");

        dialog.exportProfile(copy, file);

        final String text = Files.readString(file);
        assertTrue(text, text.contains("warnAbove=\"99.0\""));
    }

    // Whoever makes a profile for the team learns which file to commit, before it is created and after
    public void testTheNoteOfAProjectProfileNamesItsFile() {
        final List<String> asked = new ArrayList<>();
        TestDialogManager.setTestInputDialog(message -> {
            asked.add(message);
            return "dialog test shared";
        });

        dialog.clickBlankProfileInProject();

        final String note = ((WrappingLabel) dialog.originNote().getComponent(0)).getPlainText();
        assertTrue(asked.get(0), asked.get(0).startsWith(note + "\n"));
        assertTrue(note, note.contains(SharedFiles.pathOf(getProject(), ProjectProfiles.FILE_NAME)));
    }

    public void testAFileOfANewerFormatIsNotImported() throws IOException {
        final Path file = directory.resolve("newer.xml");
        Files.writeString(file, "<METRICS_PROFILE formatVersion=\"7\" name=\"Newer\" />");
        final List<String> shown = new ArrayList<>();
        TestDialogManager.setTestDialog(message -> {
            shown.add(message);
            return Messages.OK;
        }, getTestRootDisposable());
        final int before = listed().size();

        dialog.importProfile(file, getProject());

        assertEquals(List.of(MetroBundle.message("profile.import.newer-format", "newer.xml", 7, 1)), shown);
        assertEquals(before, listed().size());
        assertEmpty(ProjectProfiles.getInstance(getProject()).getProfiles());
    }
}
