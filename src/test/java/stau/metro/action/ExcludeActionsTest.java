package stau.metro.action;

import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.DataContext;
import com.intellij.openapi.actionSystem.impl.SimpleDataContext;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.BasePlatformTestCase;
import stau.metro.settings.ExcludedCode;
import stau.metro.testutil.ExcludedPaths;
import stau.metro.testutil.ShownNotifications;

import java.util.List;
import java.util.Objects;

/// Exclude from Metrics and Include in Metrics Again, in the menu of the Project view: there only for what they can act on.
public class ExcludeActionsTest extends BasePlatformTestCase {

    private VirtualFile legacy;
    private VirtualFile old;
    private VirtualFile order;
    private VirtualFile docs;
    private ShownNotifications notifications;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        old = myFixture.addFileToProject("legacy/Old.java", "package legacy; class Old {}").getVirtualFile();
        legacy = old.getParent();
        order = myFixture.addFileToProject("shop/Order.kt", "package shop\nclass Order").getVirtualFile();
        docs = myFixture.addFileToProject("docs/guide.md", "# Guide").getVirtualFile().getParent();
        ExcludedPaths.set(getProject(), getTestRootDisposable(), new String[0]);
        notifications = ShownNotifications.of(getProject(), getTestRootDisposable());
    }

    private AnActionEvent event(AnAction action, VirtualFile... files) {
        final DataContext context = SimpleDataContext.builder().add(CommonDataKeys.PROJECT, getProject())
                .add(CommonDataKeys.VIRTUAL_FILE_ARRAY, files).build();
        final AnActionEvent event = TestActionEvent.createTestEvent(action, context);
        action.update(event);
        return event;
    }

    // The text of the item over the files, null when it is not there
    private String shown(AnAction action, VirtualFile... files) {
        final AnActionEvent event = event(action, files);
        assertEquals(event.getPresentation().isVisible(), event.getPresentation().isEnabled());
        return event.getPresentation().isVisible() ? event.getPresentation().getText() : null;
    }

    private String entry(VirtualFile file) {
        return Objects.requireNonNull(ExcludedCode.entryFor(getProject(), file));
    }

    private List<String> list() {
        return ExcludedCode.of(getProject()).patterns();
    }

    public void testExcludeIsOnlyForWhatHasCode() {
        final ExcludeFromMetricsAction exclude = new ExcludeFromMetricsAction();

        assertEquals("Exclude from Metrics", shown(exclude, legacy));
        assertEquals("Exclude from Metrics", shown(exclude, old, order));
        assertNull("no Java or Kotlin", shown(exclude, docs));
        assertNull("part of the selection has none", shown(exclude, legacy, docs));
        assertNull("nothing selected", shown(exclude));
        assertNull(shown(new IncludeInMetricsAction(), legacy, order));
    }

    public void testExcludingAndIncludingAgain() {
        final ExcludeFromMetricsAction exclude = new ExcludeFromMetricsAction();
        final IncludeInMetricsAction again = new IncludeInMetricsAction();

        exclude.actionPerformed(event(exclude, legacy, order));
        assertEquals("Excluded from the metrics", notifications.next().getTitle());

        assertEquals(List.of(entry(legacy), entry(order)).stream().sorted().toList(), list());
        assertNull("already excluded", shown(exclude, legacy, order));
        assertEquals("Include in Metrics Again", shown(again, legacy, order));
        assertEquals("only what is excluded of the selection", "Include in Metrics Again", shown(again, order, docs));

        again.actionPerformed(event(again, order));

        assertEquals(List.of(entry(legacy)), list());
        assertEquals("Exclude from Metrics", shown(exclude, legacy, order));
        assertEquals("Included in the metrics again", notifications.next().getTitle());
    }

    // Taking the entry of the directory away would measure all of it
    public void testAFileThatAWiderEntryExcludesNamesTheEntry() {
        ExcludedPaths.set(getProject(), getTestRootDisposable(), "**/legacy");
        final IncludeInMetricsAction again = new IncludeInMetricsAction();

        assertEquals("Edit the List That Excludes It: **/legacy...", shown(again, old));
        assertEquals("Edit the List That Excludes It: **/legacy...", shown(again, legacy));
        assertNull(shown(new ExcludeFromMetricsAction(), old));
    }
}
