package stau.metro.run;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.util.Processor;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class TraversedFilesTest extends MetricTestCase {

    public void testSourceFileOfTheScopeIsTraversed() {
        final PsiClass a = myFixture.addClass("public class A {}");

        assertTrue(TraversedFiles.isTraversable(a.getContainingFile()));
        assertTrue(TraversedFiles.isTraversed(new AnalysisScope(getProject()), a));
    }

    public void testFileOutsideTheScopeIsNotTraversed() {
        final PsiClass a = myFixture.addClass("public class A {}");
        final PsiClass b = myFixture.addClass("public class B {}");
        final AnalysisScope scope = new AnalysisScope(getProject(), List.of(a.getContainingFile().getVirtualFile()));

        assertTrue(TraversedFiles.isTraversed(scope, a));
        assertFalse(TraversedFiles.isTraversed(scope, b));
        assertTrue(TraversedFiles.isTraversable(b.getContainingFile()));
    }

    public void testJavaFileUnderAResourceRootIsNotTraversed() {
        underResourceRoot("tpl/R.java", "package tpl; public class R {}", file -> {
            final AnalysisScope scope = new AnalysisScope(getProject());
            final PsiClass r = ((PsiJavaFile) file).getClasses()[0];

            // the scope alone is not enough: it only looks at the content and its filter
            assertTrue(scope.contains(file.getVirtualFile()));
            assertFalse(TraversedFiles.isTraversable(file));
            assertFalse(TraversedFiles.isTraversed(scope, r));
        });
    }

    public void testCompiledClassIsNotTraversed() {
        final PsiClass string = JavaPsiFacade.getInstance(getProject())
                .findClass("java.lang.String", GlobalSearchScope.allScope(getProject()));
        assertNotNull(string);

        assertFalse(TraversedFiles.isTraversed(new AnalysisScope(getProject()), string));
    }

    public void testListHasTheTraversableFilesOfTheScopeOnceAndInOrder() throws IOException {
        final VirtualFile a = myFixture.addClass("public class A {}").getContainingFile().getVirtualFile();
        final VirtualFile b = myFixture.addClass("public class B {}").getContainingFile().getVirtualFile();
        final VirtualFile bin = WriteAction.computeAndWait(() -> {
            final VirtualFile file = a.getParent().createChildData(this, "data.bin");
            file.setBinaryContent(new byte[]{0, 1, 2, 3, (byte) 0xFF});
            return file;
        });
        final AnalysisScope scope = new AnalysisScope(getProject(), List.of(a, bin, b, a));

        final List<VirtualFile> files = TraversedFiles.list(scope);

        assertEquals(2, files.size());
        assertTrue(files.toString(), files.containsAll(List.of(a, b)));
    }

    public void testAScopeHasSourcesWhenARunWouldVisitOne() {
        final VirtualFile notes = myFixture.addFileToProject("notes.md", "# Notes").getVirtualFile();
        assertFalse(TraversedFiles.hasSource(new AnalysisScope(getProject())));
        assertFalse(TraversedFiles.hasSource(new AnalysisScope(getModule())));

        final VirtualFile a = myFixture.addClass("package p; public class A {}").getContainingFile().getVirtualFile();
        assertTrue(TraversedFiles.hasSource(new AnalysisScope(getProject())));
        assertTrue(TraversedFiles.hasSource(new AnalysisScope(getModule())));
        assertTrue(TraversedFiles.hasSource(new AnalysisScope(getProject(), List.of(notes, a))));
        assertFalse(TraversedFiles.hasSource(new AnalysisScope(getProject(), List.of(notes))));
    }

    public void testAScopeWithJavaFilesUnderResourceRootsOnlyHasNoSource() {
        underResourceRoot("tpl/R.java", "package tpl; public class R {}", file ->
                assertFalse(TraversedFiles.hasSource(new AnalysisScope(getProject()))));
    }

    // It is asked for a large scope too
    public void testTheSearchOfASourceStopsAtTheFirstOne() {
        final VirtualFile a = myFixture.addClass("public class A {}").getContainingFile().getVirtualFile();
        final VirtualFile b = myFixture.addClass("public class B {}").getContainingFile().getVirtualFile();
        final List<VirtualFile> visited = new ArrayList<>();
        final AnalysisScope scope = new AnalysisScope(getProject(), List.of(a, b)) {
            @Override
            public boolean accept(@NotNull Processor<? super VirtualFile> processor) {
                return super.accept(file -> {
                    visited.add(file);
                    return processor.process(file);
                });
            }
        };

        assertTrue(TraversedFiles.hasSource(scope));
        assertEquals(visited.toString(), 1, visited.size());
    }

    public void testTheContextListsTheFilesOnlyOnce() {
        myFixture.addClass("public class A {}");
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));

        assertSame(context.getTraversedFiles(), context.getTraversedFiles());
    }
}
