package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.WriteInterruption;

import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/// The build of the dependency map under write actions: a write action that interrupts the read action of a file makes
/// the build collect the file again, and only the attempt that completes adds to the map.
public class DependencyMapWriteActionTest extends MetricTestCase {

    private static final List<String> CLASSES = List.of("p.A", "p.B", "q.C", "q.D", "r.K");

    // Each file interrupted in the middle of its collection (after its first use) and, for a Java file, once it has
    // been collected: the map is that of a build without writes
    public void testInterruptedFilesGiveTheMapOfABuildWithoutWrites() {
        myFixture.addFileToProject("p/A.java", "package p; public class A {}");
        myFixture.addFileToProject("p/B.java", "package p; public class B { A a; q.D d; }");
        myFixture.addFileToProject("q/C.java", "package q; public class C extends p.A {}");
        myFixture.addFileToProject("q/D.java", "package q; public class D { p.B b; }");
        myFixture.addFileToProject("r/K.kt", "package r\nclass K(val a: p.A) { fun d() = q.D() }\n");
        final DependencyMap plain = build(DependencyMap::new);
        final Set<VirtualFile> interruptedInTheMiddle = new HashSet<>();
        final Set<VirtualFile> interruptedAfter = new HashSet<>();

        final DependencyMap withWrites = build(() -> new DependencyMap() {
            @Override
            public void addUse(@NotNull PsiClass dependent, @NotNull PsiClass used) {
                super.addUse(dependent, used);
                if (interruptedInTheMiddle.add(dependent.getNavigationElement().getContainingFile().getVirtualFile())) {
                    interrupt();
                }
            }

            @Override
            public void collect(PsiElement element) {
                super.collect(element);
                if (interruptedAfter.add(((PsiFile) element).getVirtualFile())) {
                    interrupt();
                }
            }
        });

        assertEquals(Set.of("B.java", "C.java", "D.java", "K.kt"), names(interruptedInTheMiddle));
        assertEquals(Set.of("A.java", "B.java", "C.java", "D.java"), names(interruptedAfter));
        for (String name : CLASSES) {
            final PsiClass aClass = findClass(name);
            assertTrue(name, withWrites.isAnalysed(aClass));
            assertEquals(name, classes(plain.calculateDependencies(aClass)),
                    classes(withWrites.calculateDependencies(aClass)));
            assertEquals(name, classes(plain.calculateDependents(aClass)),
                    classes(withWrites.calculateDependents(aClass)));
            assertEquals(name, packages(plain.calculatePackageDependencies(aClass)),
                    packages(withWrites.calculatePackageDependencies(aClass)));
            assertEquals(name, packages(plain.calculatePackageDependents(aClass)),
                    packages(withWrites.calculatePackageDependents(aClass)));
        }
        assertEquals(Set.of("p.A", "q.D"), classes(withWrites.calculateDependencies(findClass("r.K"))));
    }

    // The use that the interrupted attempt saw is gone after the write: the map does not keep it
    public void testAUseThatAWriteRemovesIsNotKept() {
        myFixture.addClass("package p; public class A {}");
        final PsiClass b = myFixture.addClass("package p; public class B { A a; }");
        final AtomicBoolean removed = new AtomicBoolean();

        final DependencyMap map = build(() -> new DependencyMap() {
            @Override
            public void collect(PsiElement element) {
                super.collect(element);
                if (((PsiFile) element).getName().equals("B.java") && !removed.getAndSet(true)) {
                    WriteInterruption.interrupt(getProject(), () -> b.getFields()[0].delete());
                }
            }
        });

        assertTrue(removed.get());
        assertEquals(0, b.getFields().length);
        assertTrue(map.isAnalysed(b));
        assertEquals(Set.of(), classes(map.calculateDependencies(b)));
        assertEquals(Set.of(), classes(map.calculateDependents(findClass("p.A"))));
    }

    private void interrupt() {
        WriteInterruption.interrupt(getProject(), () -> PsiManager.getInstance(getProject()).dropPsiCaches());
    }

    private PsiClass findClass(String name) {
        final PsiClass aClass = JavaPsiFacade.getInstance(getProject())
                .findClass(name, GlobalSearchScope.allScope(getProject()));
        assertNotNull(name, aClass);
        return aClass;
    }

    private static Set<String> names(Collection<VirtualFile> files) {
        return files.stream().map(VirtualFile::getName).collect(Collectors.toSet());
    }

    private static Set<String> classes(Collection<PsiClass> classes) {
        return sorted(classes, PsiClass::getQualifiedName);
    }

    private static Set<String> packages(Collection<PsiPackage> packages) {
        return sorted(packages, PsiPackage::getQualifiedName);
    }

    private static <T> Set<String> sorted(Collection<T> elements, Function<T, String> name) {
        return elements.stream().map(name).collect(Collectors.toCollection(TreeSet::new));
    }

    /// Builds in a pooled thread under a progress indicator, as the task of a run does, while the EDT dispatches the
    /// write actions that the map asks for.
    private DependencyMap build(Supplier<DependencyMap> newMap) {
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final CompletableFuture<DependencyMap> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                future.complete(ProgressManager.getInstance().runProcess(
                        () -> DependencyMap.build(context, newMap), new EmptyProgressIndicator()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }
}
