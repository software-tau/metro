package stau.metro.action;

import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.ComboBox;
import com.intellij.testFramework.HeavyPlatformTestCase;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.ui.UiInterceptors;
import com.intellij.util.ui.UIUtil;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.FakeChangedFilesProvider;
import stau.metro.testutil.Profiles;
import stau.metro.ui.profile.MetricsConfigurationDialog;
import stau.metro.ui.profile.ProfilesDialogAccess;

import java.util.List;
import java.util.function.Consumer;

/// The profile selected in the IDE is a project profile of another open project, for which this one sees the Quick
/// health check. A dialog that is cancelled here leaves the other project its profile.
public class ProfileOfAnotherProjectTest extends HeavyPlatformTestCase {

    private MetricsProfileRepository repository;
    private MetricsProfile originalSelection;
    private Project other;
    private MetricsProfile ofOther;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
        other = PlatformTestUtil.loadAndOpenProject(createTempDir("other").toPath(), getTestRootDisposable());
        ofOther = repository.createEmptyProfile("Team", other);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            repository.deleteProfile(ofOther);
            repository.setSelectedProfile(originalSelection);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            other = null;
            ofOther = null;
            super.tearDown();
        }
    }

    private void assertTheOtherProjectKeepsItsProfile() {
        assertSame(ofOther, repository.getSelectedProfile());
        assertSame(ofOther, repository.getSelectedProfile(other));
        assertSame(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK),
                repository.getSelectedProfile(getProject()));
    }

    public void testCancellingTheProfilesDialog() {
        assertTheOtherProjectKeepsItsProfile();

        inTheProfilesDialog(MetricsConfigurationDialog::doCancelAction);
        assertTheOtherProjectKeepsItsProfile();

        inTheProfilesDialog(dialog -> {
            ProfilesDialogAccess.choose(dialog, Profiles.prebuilt("complexity"));
            assertSame(Profiles.prebuilt("complexity"), repository.getSelectedProfile(other));
            dialog.doCancelAction();
        });
        assertTheOtherProjectKeepsItsProfile();
    }

    public void testCancellingCalculateMetrics() {
        new FakeChangedFilesProvider(List.of()).install(getTestRootDisposable());
        final ProjectMetricsAction action = new ProjectMetricsAction();
        UIUtil.findComponentsOfType(action.getAdditionalActionSettings(getProject(), null), ComboBox.class).stream()
                .filter(combo -> combo.getSelectedItem() instanceof MetricsProfile).findFirst().orElseThrow()
                .setSelectedItem(Profiles.prebuilt("complexity"));
        assertSame(Profiles.prebuilt("complexity"), repository.getSelectedProfile());

        action.canceled();

        assertTheOtherProjectKeepsItsProfile();
    }

    private void inTheProfilesDialog(Consumer<MetricsConfigurationDialog> use) {
        final boolean[] opened = {false};
        UiInterceptors.registerPossible(getTestRootDisposable(),
                new UiInterceptors.UiInterceptor<>(MetricsConfigurationDialog.class) {
                    @Override
                    protected void doIntercept(MetricsConfigurationDialog dialog) {
                        opened[0] = true;
                        use.accept(dialog);
                    }
                });
        final MetricsProfilesAction action = new MetricsProfilesAction();
        action.actionPerformed(
                TestActionEvent.createTestEvent(action, SimpleDataContext.getProjectContext(getProject())));
        assertTrue(opened[0]);
    }
}
