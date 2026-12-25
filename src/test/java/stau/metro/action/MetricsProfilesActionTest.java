package stau.metro.action;

import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import com.intellij.ui.UiInterceptors;
import stau.metro.core.PrebuiltMetricProfile;
import stau.metro.i18n.StauLocale;
import stau.metro.profile.MetricsProfile;
import stau.metro.profile.MetricsProfileRepository;
import stau.metro.testutil.Profiles;
import stau.metro.ui.profile.MetricsConfigurationDialog;
import stau.metro.ui.profile.ProfilesDialogAccess;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;
import java.util.function.Consumer;

/// Metrics Profiles opens the dialog of the profiles without going through Calculate Metrics
public class MetricsProfilesActionTest extends BasePlatformTestCase {

    private static final String ACTION_ID = "StauMetro.MetricsProfiles";

    private MetricsProfileRepository repository;
    private MetricsProfile originalSelection;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        repository = MetricsProfileRepository.getInstance();
        originalSelection = repository.getSelectedProfile();
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            repository.setSelectedProfile(originalSelection);
        } finally {
            super.tearDown();
        }
    }

    public void testItIsWithTheOtherActionsOfThePluginInTheCodeMenu() {
        final AnAction action = ActionManager.getInstance().getAction(ACTION_ID);
        assertTrue(String.valueOf(action), action instanceof MetricsProfilesAction);
        final DefaultActionGroup group =
                (DefaultActionGroup) ActionManager.getInstance().getAction("StauMetro.Actions");
        assertTrue(Arrays.asList(group.getChildren(ActionManager.getInstance())).contains(action));
    }

    public void testItsTextFollowsTheLanguageOfThePlugin() {
        final MetricsProfilesAction action = new MetricsProfilesAction();
        assertEquals("Metrics Profiles...", textIn(Locale.ENGLISH, action));
        assertEquals("Perfiles de métricas...", textIn(StauLocale.SPANISH, action));
    }

    private static String textIn(Locale locale, AnAction action) {
        return StauLocale.withOverride(locale, () -> {
            final AnActionEvent event = TestActionEvent.createTestEvent(action);
            action.update(event);
            return event.getPresentation().getText();
        });
    }

    // Looking at a profile in the dialog selects it, and the editor judges with it
    public void testCancellingTheDialogLeavesTheSelectedProfile() {
        final MetricsProfile before = Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK);
        final MetricsProfile seen = Profiles.prebuilt("complexity");
        repository.setSelectedProfile(before);

        inTheDialog(dialog -> {
            ProfilesDialogAccess.choose(dialog, seen);
            assertSame(seen, repository.getSelectedProfile(getProject()));
            dialog.doCancelAction();
        });
        assertSame(before, repository.getSelectedProfile(getProject()));

        inTheDialog(dialog -> {
            ProfilesDialogAccess.choose(dialog, seen);
            dialog.close(DialogWrapper.OK_EXIT_CODE);
        });
        assertSame(seen, repository.getSelectedProfile(getProject()));
    }

    // Applying a copy and leaving with Escape is how a profile of one's own is made: the editor has to follow it
    public void testCancellingAfterApplyKeepsTheProfileThatWasApplied() throws IOException {
        repository.setSelectedProfile(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK));
        final MetricsProfile mine =
                repository.duplicateSelectedProfile(repository.generateNewProfileName("action test applied"));
        repository.setSelectedProfile(Profiles.prebuilt(PrebuiltMetricProfile.QUICK_HEALTH_CHECK));
        try {
            inTheDialog(dialog -> {
                ProfilesDialogAccess.choose(dialog, mine);
                ProfilesDialogAccess.toggleTheFirstGroupAndApply(dialog);
                ProfilesDialogAccess.choose(dialog, Profiles.prebuilt("complexity"));
                dialog.doCancelAction();
            });

            assertSame(mine, repository.getSelectedProfile(getProject()));
        } finally {
            repository.deleteProfile(mine);
        }
    }

    private void inTheDialog(Consumer<MetricsConfigurationDialog> use) {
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
        action.actionPerformed(TestActionEvent.createTestEvent(action));
        assertTrue(opened[0]);
    }
}
