package stau.metro.metrics.dependency;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.progress.EmptyProgressIndicator;
import com.intellij.openapi.progress.ProgressManager;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiDocumentManager;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.PlatformTestUtil;
import org.jetbrains.annotations.NotNull;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.WriteInterruption;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/// The package and the test condition of a class are looked up in the project index once per class for the whole
/// build, not once per reference, and a pair of classes that is already registered adds nothing and looks nothing up.
public class DependencyMapClassFactsTest extends MetricTestCase {

    /// A map that counts the look ups of the facts of each class.
    private static class CountingMap extends DependencyMap {
        final Map<PsiClass, Integer> lookUps = new HashMap<>();

        @Override
        ClassFacts lookUpFacts(PsiClass aClass) {
            lookUps.merge(aClass, 1, Integer::sum);
            return super.lookUpFacts(aClass);
        }

        int lookUpsOf(PsiClass aClass) {
            return lookUps.getOrDefault(aClass, 0);
        }
    }

    public void testEveryReferenceOfAPairIsRegisteredOnceAndLooksUpNothingMore() {
        final PsiClass a = myFixture.addClass("package p; public class A {}");
        final PsiClass b = myFixture.addClass("package q; public class B {}");
        final CountingMap map = new CountingMap();

        for (int i = 0; i < 50; i++) {
            map.addUse(b, a);
        }

        assertEquals(1, map.lookUpsOf(a));
        assertEquals(1, map.lookUpsOf(b));
        assertEquals(Set.of("p.A"), classes(map.calculateDependencies(b)));
        assertEquals(Set.of("q.B"), classes(map.calculateDependents(a)));
        assertEquals(Set.of("p"), packages(map.calculatePackageDependencies(b)));
        assertEquals(Set.of("q"), packages(map.calculatePackageDependents(a)));
    }

    public void testAClassIsLookedUpOnceForAllItsPairs() {
        final PsiClass a = myFixture.addClass("package p; public class A {}");
        final PsiClass b = myFixture.addClass("package p; public class B {}");
        final PsiClass c = myFixture.addClass("package q; public class C {}");
        final CountingMap map = new CountingMap();

        for (int i = 0; i < 10; i++) {
            map.addUse(c, a);
            map.addUse(c, b);
            map.addUse(b, a);
        }

        assertEquals(1, map.lookUpsOf(a));
        assertEquals(1, map.lookUpsOf(b));
        assertEquals(1, map.lookUpsOf(c));
        assertEquals(Set.of("p.A", "p.B"), classes(map.calculateDependencies(c)));
        assertEquals(Set.of("p.A"), classes(map.calculateDependencies(b)));
        assertEquals(Set.of("p.B", "q.C"), classes(map.calculateDependents(a)));
    }

    public void testAUseThatDoesNotCountLooksNothingUp() {
        final PsiClass a = myFixture.addClass("package p; public class A {}");
        final CountingMap map = new CountingMap();

        map.addUse(a, a);

        assertEquals(0, map.lookUpsOf(a));
    }

    // a use from a test class is a dependency of the test class only, and what is a test is judged once per class
    public void testTheTestConditionIsKeptPerClass() {
        underTestRoot(() -> {
            final PsiClass foo = myFixture.addClass("package p; public class Foo {}");
            final PsiClass fooTest = ((PsiJavaFile) myFixture.addFileToProject("tests/p/FooTest.java",
                    "package p; public class FooTest { Foo foo; }")).getClasses()[0];
            final CountingMap map = new CountingMap();

            for (int i = 0; i < 20; i++) {
                map.addUse(fooTest, foo);
            }

            assertEquals(1, map.lookUpsOf(foo));
            assertEquals(1, map.lookUpsOf(fooTest));
            assertEquals(Set.of("p.Foo"), classes(map.calculateDependencies(fooTest)));
            assertEquals(Set.of(), classes(map.calculateDependents(foo)));
            assertEquals(Set.of(), packages(map.calculatePackageDependents(foo)));
        });
    }

    // Over a whole build, with the many references that the files make: a look up for each class, no more
    public void testABuildLooksEachClassUpOnce() {
        myFixture.addFileToProject("p/A.java", "package p; public class A { static int n; }");
        myFixture.addFileToProject("p/B.java", """
                package p;
                public class B {
                    A a = new A();
                    A other(A x) { return x == a ? new A() : A.class.cast(x); }
                    int n() { return A.n + A.n; }
                }
                """);
        myFixture.addFileToProject("q/C.java", """
                package q;
                public class C {
                    p.A a; p.B b;
                    p.A first() { return a; }
                    p.B second() { return b == null ? new p.B() : b; }
                }
                """);

        final CountingMap map = build(CountingMap::new);

        for (String name : Set.of("p.A", "p.B", "q.C")) {
            assertTrue(name, map.lookUpsOf(findClass(name)) <= 1);
        }
        assertEquals(Set.of("p.A", "p.B"), classes(map.calculateDependencies(findClass("q.C"))));
        assertEquals(Set.of("p.B", "q.C"), classes(map.calculateDependents(findClass("p.A"))));
        assertEquals(Set.of("p"), packages(map.calculatePackageDependencies(findClass("q.C"))));
        assertEquals(Set.of("q"), packages(map.calculatePackageToPackageDependents(
                JavaPsiFacade.getInstance(getProject()).findPackage("p"))));
    }

    // What an attempt at a file that a write action interrupts found out of a class is not kept: the write moves A to
    // another package and B to use it there, and B, collected again, has the new package among its package
    // dependencies
    public void testWhatAnInterruptedAttemptFoundOutIsNotKept() {
        final PsiClass a = myFixture.addClass("package p; public class A {}");
        final PsiFile bFile = myFixture.addClass("package q; public class B { p.A a; }").getContainingFile();
        final AtomicBoolean moved = new AtomicBoolean();

        final CountingMap map = build(() -> new CountingMap() {
            @Override
            public void collect(PsiElement element) {
                super.collect(element);
                if (((PsiFile) element).getName().equals("B.java") && !moved.getAndSet(true)) {
                    WriteInterruption.interrupt(getProject(),
                            () -> {
                                ((PsiJavaFile) a.getContainingFile()).setPackageName("r");
                                final PsiDocumentManager documents = PsiDocumentManager.getInstance(getProject());
                                documents.getDocument(bFile).setText("package q; public class B { r.A a; }");
                                documents.commitAllDocuments();
                            });
                }
            }
        });

        assertTrue(moved.get());
        final PsiClass b = findClass("q.B");
        assertEquals(Set.of("r"), packages(map.calculatePackageDependencies(b)));
        assertEquals(Set.of("q"), packages(map.calculatePackageDependents(findClass("r.A"))));
        assertEquals(Set.of("r"), packages(map.calculatePackageToPackageDependencies(
                JavaPsiFacade.getInstance(getProject()).findPackage("q"))));
    }

    private PsiClass findClass(String name) {
        final PsiClass aClass = JavaPsiFacade.getInstance(getProject())
                .findClass(name, GlobalSearchScope.allScope(getProject()));
        assertNotNull(name, aClass);
        return aClass;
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
    private <T extends DependencyMap> T build(Supplier<T> newMap) {
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final CompletableFuture<T> future = new CompletableFuture<>();
        ApplicationManager.getApplication().executeOnPooledThread(() -> {
            try {
                future.complete(ProgressManager.getInstance().runProcess(
                        () -> buildMap(context, newMap), new EmptyProgressIndicator()));
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        return PlatformTestUtil.waitForFuture(future, 60_000);
    }

    private static <T extends DependencyMap> @NotNull T buildMap(RunContext context, Supplier<T> newMap) {
        final DependencyMap map = DependencyMap.build(context, newMap::get);
        @SuppressWarnings("unchecked") final T typed = (T) map;
        return typed;
    }
}
