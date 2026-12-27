package stau.metro.ui.results;

import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.Presentation;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.ui.TestDialogManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiClass;
import com.intellij.testFramework.PlatformTestUtil;
import com.intellij.testFramework.TestActionEvent;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import stau.metro.core.MetricLevel;
import stau.metro.run.MetricsRun;
import stau.metro.settings.ExcludedCode;
import stau.metro.testutil.ExcludedPaths;
import stau.metro.testutil.Languages;
import stau.metro.testutil.ShownNotifications;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static stau.metro.testutil.ShownNotifications.textOf;

/// Exclude Package from Metrics, in the menu of a row of the results.
public class ExcludePackageActionTest extends LightJavaCodeInsightFixtureTestCase {

    private MetricsRun run;
    private VirtualFile legacy;
    private ShownNotifications notifications;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        run = new MetricsRun();
        final PsiClass old = myFixture.addClass("package shop.legacy; public class Old {}");
        legacy = old.getContainingFile().getVirtualFile().getParent();
        run.getResults(MetricLevel.CLASS).setElementForMeasuredObject("shop.legacy.Old", old);
        final PsiClass alone = myFixture.addClass("public class Alone {}");
        run.getResults(MetricLevel.CLASS).setElementForMeasuredObject("Alone", alone);
        ExcludedPaths.set(getProject(), getTestRootDisposable(), new String[0]);
        notifications = ShownNotifications.of(getProject(), getTestRootDisposable());
    }

    private AnActionEvent updated(MetricLevel level, String element) {
        final ExcludePackageAction action = ExcludePackageAction.of(getProject(), level, run.getResults(level), element)
                .getFirst();
        final AnActionEvent event = TestActionEvent.createTestEvent(action);
        action.update(event);
        return event;
    }

    public void testItNamesThePackageOfTheRow() {
        assertEquals("Exclude Package shop.legacy from Metrics",
                updated(MetricLevel.PACKAGE, "shop.legacy").getPresentation().getText());
        assertEquals("Exclude Package shop.legacy from Metrics",
                updated(MetricLevel.CLASS, "shop.legacy.Old").getPresentation().getText());
        assertFalse("the default package", updated(MetricLevel.CLASS, "Alone").getPresentation().isVisible());
        assertFalse("an element that is gone", updated(MetricLevel.CLASS, "shop.Gone").getPresentation().isVisible());
        for (MetricLevel level : List.of(MetricLevel.PROJECT, MetricLevel.MODULE, MetricLevel.FILE_TYPE)) {
            assertEmpty(ExcludePackageAction.of(getProject(), level, run.getResults(level), "x"));
        }
    }

    // A Kotlin file may be anywhere, whatever package it says
    public void testItExcludesTheDirectoriesOfThePackageAndItsFilesOutOfThem() {
        final VirtualFile elsewhere = myFixture.addFileToProject("misc/Loose.kt", "package shop.legacy\nclass Loose")
                .getVirtualFile();

        assertEquals(Stream.of(legacy, elsewhere)
                        .map(file -> Objects.requireNonNull(ExcludedCode.entryFor(getProject(), file))).sorted().toList(),
                ExcludePackageAction.pathsOf(getProject(), "shop.legacy"));
        assertEmpty(ExcludePackageAction.pathsOf(getProject(), "no.such"));
    }

    public void testItSaysThatTheSubpackagesGoToo() {
        final PsiClass order = myFixture.addClass("package shop; public class Order {}");
        run.getResults(MetricLevel.CLASS).setElementForMeasuredObject("shop.Order", order);

        final Presentation presentation = updated(MetricLevel.CLASS, "shop.Order").getPresentation();
        assertEquals("Exclude shop and Its Subpackages from Metrics", presentation.getText());
        assertEquals("Stop measuring the directories of the package, with everything in them. It can be undone.",
                presentation.getDescription());
        Languages.spanish(() -> assertEquals("Excluir de las métricas shop y sus subpaquetes",
                updated(MetricLevel.CLASS, "shop.Order").getPresentation().getText()));
        assertEquals("Exclude Package shop.legacy from Metrics",
                updated(MetricLevel.CLASS, "shop.legacy.Old").getPresentation().getText());
    }

    // Half of the project, or less, goes without a question
    public void testItAddsThePackageToTheList() {
        TestDialogManager.setTestDialog(message -> {
            throw new AssertionError(message);
        }, getTestRootDisposable());

        perform("shop.legacy.Old");
        assertTrue(textOf(notifications.next()).startsWith("Excluded from the metrics\n"));

        assertTrue(ExcludedCode.contains(getProject(), legacy));
        assertFalse(ExcludedCode.contains(getProject(), legacy.getParent()));
    }

    public void testItAsksBeforeLeavingOutMostOfTheProject() {
        final PsiClass order = myFixture.addClass("package shop; public class Order {}");
        run.getResults(MetricLevel.CLASS).setElementForMeasuredObject("shop.Order", order);
        final List<String> questions = new ArrayList<>();
        final AtomicInteger answer = new AtomicInteger(Messages.CANCEL);
        TestDialogManager.setTestDialog(message -> {
            questions.add(message);
            return answer.get();
        }, getTestRootDisposable());

        perform("shop.Order");
        PlatformTestUtil.waitWithEventsDispatching("not asked", () -> !questions.isEmpty(), 10);
        assertEquals(List.of("The metrics will leave out 2 of the 3 Java and Kotlin files of the project."), questions);
        assertFalse(ExcludedCode.contains(getProject(), legacy));

        answer.set(Messages.OK);
        perform("shop.Order");
        assertNotNull(notifications.next());
        assertEquals(2, questions.size());
        assertTrue(ExcludedCode.contains(getProject(), legacy));
    }

    private void perform(String type) {
        ExcludePackageAction.of(getProject(), MetricLevel.CLASS, run.getResults(MetricLevel.CLASS), type)
                .getFirst().actionPerformed(updated(MetricLevel.CLASS, type));
    }
}
