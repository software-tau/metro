package stau.metro.ui.ci;

import com.intellij.notification.Notification;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import org.jdom.Element;
import stau.metro.ci.CiProject;
import stau.metro.ci.CiProvider;
import stau.metro.i18n.MetroBundle;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.profile.ProjectProfiles;
import stau.metro.testutil.ShownNotifications;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/// What is written once the dialog is accepted.
public class CiSetupTest extends BasePlatformTestCase {

    // The dialog refuses such a profile, but the file may have changed since, as with a merge outside the IDE
    public void testNothingIsWrittenForAProfileThatCannotBeCopiedToTheProject() throws Exception {
        final MetricsProfileRepository repository = MetricsProfileRepository.getInstance();
        final MetricsProfile previous = repository.getSelectedProfile();
        final Path root = FileUtil.createTempDirectory("stau-metro-ci", null, true).toPath().toRealPath();
        final MetricsProfile mine = repository.createEmptyProfile("ci setup test");
        final ProjectProfiles profiles = ProjectProfiles.getInstance(getProject());
        final CiProject facts = new CiProject(root, "", CiProvider.GITHUB, null, Map.of(), List.of());
        final SetUpCiDialog dialog = new SetUpCiDialog(getProject(), facts, null);
        final ShownNotifications shown = ShownNotifications.of(getProject(), getTestRootDisposable());
        try {
            dialog.profilesCombo().setItem(mine);
            profiles.loadState(new Element("state").setAttribute("formatVersion", "99"));

            new CiSetup(getProject(), facts, dialog.choices()).apply(profile -> fail("no baseline without the job"));

            final Notification notification = shown.next();
            assertEquals(MetroBundle.message("ci.failed.title"), notification.getTitle());
            assertEquals(profiles.problem(), notification.getContent());
            try (var files = Files.list(root)) {
                assertEquals(List.of(), files.toList());
            }
            assertEmpty(profiles.getProfiles());
            assertSame(mine, repository.getSelectedProfile());
        } finally {
            Disposer.dispose(dialog.getDisposable());
            profiles.noStateLoaded();
            repository.deleteProfile(mine);
            repository.setSelectedProfile(previous);
        }
    }
}
