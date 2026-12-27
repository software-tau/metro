package stau.metro.action;

import com.intellij.openapi.actionSystem.ActionGroup;
import com.intellij.openapi.actionSystem.ActionManager;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.DefaultActionGroup;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.testFramework.DumbModeTestUtils;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.changes.FakeChanges;
import stau.metro.testutil.Languages;

import java.util.List;

/// Check My Changes, in the Code menu and by its name.
public class CheckMyChangesActionTest extends BasePlatformTestCase {

    private static AnAction action() {
        final AnAction action = ActionManager.getInstance().getAction("StauMetro.CheckMyChanges");
        assertInstanceOf(action, CheckMyChangesAction.class);
        return action;
    }

    private Presentation presentation() {
        final var event = TestActionEvent.createTestEvent(action());
        Languages.english(() -> action().update(event));
        return event.getPresentation();
    }

    public void testItNeedsVersionControlAndTheIndexes() {
        final FakeChanges changes = FakeChanges.install(getTestRootDisposable());
        assertFalse(presentation().isEnabled());
        assertTrue("it is there, and says why", presentation().isVisible());
        assertEquals("The project is not under version control, so there are no changes to compare.",
                presentation().getDescription());

        changes.are(List::of);
        assertTrue(presentation().isEnabled());
        assertEquals("Check My Changes", presentation().getText());
        DumbModeTestUtils.runInDumbModeSynchronously(getProject(), () -> assertFalse(presentation().isEnabled()));
    }

    public void testItIsInTheMenuBesideTheOthers() {
        final ActionGroup group = (ActionGroup) ActionManager.getInstance().getAction("StauMetro.Actions");
        assertTrue(List.of(((DefaultActionGroup) group)
                .getChildren(ActionManager.getInstance())).contains(action()));
    }
}
