package stau.metro.metrics.project;

import com.intellij.analysis.AnalysisScope;
import com.intellij.openapi.application.WriteAction;
import com.intellij.openapi.roots.ProjectFileIndex;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.openapi.vfs.LocalFileSystem;
import com.intellij.openapi.vfs.VfsUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiManager;
import com.intellij.platform.backend.workspace.WorkspaceModel;
import com.intellij.platform.workspace.storage.url.VirtualFileUrl;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.workspaceModel.ide.ProjectRootEntityKt;
import org.jetbrains.jps.model.java.JavaResourceRootType;
import stau.metro.core.Metric;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.dependency.InheritorMap;
import stau.metro.metrics.filetypes.FileTypeMetrics;
import stau.metro.metrics.modules.ModuleMetrics;
import stau.metro.metrics.packages.PackageMetrics;
import stau.metro.run.FileElements;
import stau.metro.run.MetricPass;
import stau.metro.run.TraversedFiles;
import stau.metro.testutil.MetricTestCase;
import stau.metro.testutil.RecordingResultSink;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class ProjectMetricValuesTest extends MetricTestCase {

    // One comment-only line and one trailing comment in a five-line file
    private static final String COMMENTED_CLASS = """
            package p;
            // note
            public class A {
                int x; // trailing
            }
            """;

    // Guard: passes before the change too; the module of a file without Java still counts
    public void testNumModulesCountsAModuleWithoutJavaFiles() {
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("p/K.kt", "package p\nfun f() = 1\n"),
                myFixture.addFileToProject("p/notes.xml", "<a>\n  <b/>\n</a>\n"));
        assertEquals(1.0, calculate(ProjectMetrics.NUM_MODULES_IN_PROJECT, files).get("project"));
    }

    // A file in the content of the project (a project root, as the IDE registers for the directory of a project
    // outside every module) but in no module: the run traverses it, and it adds no module
    // getOrCreateFromUrl is deprecated in 2026.3 for storeAndGet, which 2026.2 lacks
    @SuppressWarnings("deprecation")
    public void testNumModulesCountsOnlyRealModules() throws IOException {
        final File rootDir = FileUtil.createTempDirectory("stau-root", null);
        VirtualFileUrl rootUrl = null;
        try {
            final VirtualFile root = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(rootDir);
            assertNotNull(root);
            rootUrl = WorkspaceModel.getInstance(getProject()).getVirtualFileUrlManager()
                    .getOrCreateFromUrl(root.getUrl());
            ProjectRootEntityKt.registerProjectRootBlocking(getProject(), rootUrl);
            final VirtualFile notesFile = WriteAction.compute(() -> {
                final VirtualFile created = root.createChildData(this, "notes.xml");
                VfsUtil.saveText(created, "<a/>\n");
                return created;
            });
            final PsiFile notes = PsiManager.getInstance(getProject()).findFile(notesFile);
            assertNotNull(notes);
            assertNull(ProjectFileIndex.getInstance(getProject()).getModuleForFile(notesFile));
            assertTrue(TraversedFiles.isTraversable(notes));
            final List<PsiFile> files = List.of(myFixture.addClass("package p; public class A {}").getContainingFile(),
                    notes);
            assertEquals(1.0, calculate(ProjectMetrics.NUM_MODULES_IN_PROJECT, files).get("project"));
        } finally {
            if (rootUrl != null) {
                ProjectRootEntityKt.unregisterProjectRootBlocking(getProject(), rootUrl);
            }
            FileUtil.delete(rootDir);
        }
    }

    // Guard: file type metrics see every traversed file, not only the Java ones
    public void testFileTypeMetricsCountNonJavaFiles() {
        final List<PsiFile> files = List.of(
                myFixture.addClass("package p;\npublic class A {}\n").getContainingFile(),
                myFixture.addFileToProject("p/notes.xml", "<a>\n  <b/>\n</a>\n"));
        final Map<String, Double> values = calculate(FileTypeMetrics.NUM_FILES, files);
        assertEquals(1.0, values.get("JAVA"));
        assertEquals(1.0, values.get("XML"));
    }

    public void testTrueCommentRatioIsTheSameForPackageModuleAndProject() {
        final List<PsiFile> files = List.of(myFixture.addClass(COMMENTED_CLASS).getContainingFile());
        final double packageRatio = calculate(PackageMetrics.TRUE_COMMENT_RATIO, files).get("p");
        final double moduleRatio = calculate(ModuleMetrics.TRUE_COMMENT_RATIO, files).get(getModule().getName());
        final double projectRatio = calculate(ProjectMetrics.TRUE_COMMENT_RATIO, files).get("project");

        assertEquals(0.25, packageRatio, 1e-9);
        assertEquals(packageRatio, moduleRatio, 1e-9);
        assertEquals(packageRatio, projectRatio, 1e-9);
    }

    public void testCouplingFactorCountsNestedClasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.COUPLING_FACTOR,
                """
                package p;
                public class Outer {
                    static class Inner {
                        q.B b;
                    }
                }
                """,
                "package q; public class B {}");

        // Outer, Outer.Inner and B: one dependency out of six possible directed pairs
        assertEquals(1.0 / 6.0, values.get("project"), 1e-9);
    }

    public void testCouplingFactorOfMutualDependencyIsOneHundredPercent() {
        final Map<String, Double> values = calculate(ProjectMetrics.COUPLING_FACTOR,
                "public class A { B b; }",
                "public class B { A a; }");

        assertEquals(1.0, values.get("project"), 1e-9);
    }

    public void testCouplingFactorOfASingleClassHasNoValue() {
        final Map<String, Double> values = calculate(ProjectMetrics.COUPLING_FACTOR, "public class A {}");

        assertTrue(Double.isNaN(values.get("project")));
    }

    public void testAttributeHidingFactorIgnoresMembersOfAnonymousAndLocalClasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR,
                "package p; public class A { protected int p; }",
                "package q; public class C extends p.A {}",
                "package r; public class B { { new Object() { int hidden; }; class L { int x; } } }");

        // 3 classes. The only viewer of the protected member of A is the subclass C (other package): (2 - 1) / 2.
        // Were the two package-private members of the anonymous and local classes counted, B alone in r would see
        // them and nobody else: 3 members, (6 - 1) / 6
        assertEquals(0.5, values.get("project"), 1e-9);
    }

    public void testMethodHidingFactorIgnoresMembersOfAnonymousAndLocalClasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_HIDING_FACTOR,
                "package p; public class A { protected void m() {} }",
                "package q; public class C extends p.A {}",
                "package r; public class B { { new Object() { void hidden() {} }; class L { void y() {} } } }");

        // 3 classes. The only viewer of the protected member of A is the subclass C (other package): (2 - 1) / 2.
        // Were the two package-private members of the anonymous and local classes counted, B alone in r would see
        // them and nobody else: 3 members, (6 - 1) / 6
        assertEquals(0.5, values.get("project"), 1e-9);
    }

    public void testAttributeHidingFactorDoesNotCountAnonymousSubclasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR,
                "package p; public class A { protected int p; }",
                "package q; public class C extends p.A {}",
                "package q; public class B { { new p.A() {}; } }");

        // the anonymous subclass is no class of the population: only C sees the protected member (other package)
        assertEquals(0.5, values.get("project"), 1e-9);
    }

    public void testMethodHidingFactorDoesNotCountAnonymousSubclasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_HIDING_FACTOR,
                "package p; public class A { protected void m() {} }",
                "package q; public class C extends p.A {}",
                "package q; public class B { { new p.A() {}; } }");

        // the anonymous subclass is no class of the population: only C sees the protected member (other package)
        assertEquals(0.5, values.get("project"), 1e-9);
    }

    public void testPolymorphismFactorIgnoresRedeclarationsInSubinterfaces() {
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                "public interface I { void m(); }",
                "public interface J extends I { void m(); }",
                "public class C implements J { public void m() {} }");

        assertEquals(1.0, values.get("project"), 1e-9);
    }

    public void testCouplingFactorIgnoresInheritance() {
        final Map<String, Double> values = calculate(ProjectMetrics.COUPLING_FACTOR,
                "public class A {}",
                "public class B extends A { A other; }");

        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testCouplingFactorIgnoresDeepInheritanceOfInterfaces() {
        final Map<String, Double> values = calculate(ProjectMetrics.COUPLING_FACTOR,
                "public interface I {}",
                "public interface J extends I {}",
                "public class B implements J { I other; }");

        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testCouplingFactorOnlyCountsClassesOfTheScope() {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addClass("public class A { B b; C c; }").getContainingFile());
        files.add(myFixture.addClass("public class B {}").getContainingFile());
        myFixture.addClass("public class C {}");

        final Map<String, Double> values = calculate(ProjectMetrics.COUPLING_FACTOR,
                new AnalysisScope(getProject(), files.stream().map(PsiFile::getVirtualFile).toList()), files);

        assertEquals(0.5, values.get("project"), 1e-9);
    }

    public void testPolymorphismFactorIgnoresOverridesOfLibraryMethods() {
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                "public class A { public void m() {} public String toString() { return \"\"; } }",
                "public class B extends A {}");

        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testPolymorphismFactorIgnoresConstructorsAndStaticMethods() {
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                "public class A { public A() {} public static void s() {} public void m() {} }",
                "public class B extends A { public void m() {} }");

        assertEquals(1.0, values.get("project"), 1e-9);
    }

    public void testPolymorphismFactorWithOnlyLibraryOverridesHasNoValue() {
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                "public class A { public String toString() { return \"\"; } }");

        assertTrue(Double.isNaN(values.get("project")));
    }

    public void testPolymorphismFactorNeverExceedsOneWithLibraryOverridesDownTheHierarchy() {
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                "public class A { public void m() {} public String toString() { return \"\"; }"
                        + " public boolean equals(Object o) { return false; } }",
                "public class B extends A { public String toString() { return \"b\"; }"
                        + " public boolean equals(Object o) { return true; } }");

        assertEquals(2.0 / 3.0, values.get("project"), 1e-9);
    }

    public void testPolymorphismFactorIgnoresFinalMethods() {
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                "public class A { public final void f() {} public void m() {} }",
                "public class B extends A { public void m() {} }");

        assertEquals(1.0, values.get("project"), 1e-9);
    }

    public void testPolymorphismFactorCountsAFinalOverrideWithoutAddingPotentials() {
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                "public class A { public void m() {} }",
                "public class B extends A { @Override public final void m() {} }");

        // A.m adds 1 potential (one subclass); B.m is an override although it is final: 1/1
        assertEquals(1.0, values.get("project"), 1e-9);
    }

    public void testProtectedAttributeIsVisibleToTheClassesOfItsPackage() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR,
                "package p; public class A { protected int x; }", "package p; class B {}", "package p; class C {}");

        // protected includes package access: no hiding at all
        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testPackageAttributeIsVisibleToTheClassesOfItsPackage() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR,
                "package p; public class A { int x; }", "package p; class B {}", "package p; class C {}");

        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testProtectedMethodIsVisibleToTheClassesOfItsPackage() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_HIDING_FACTOR,
                "package p; public class A { protected void m() {} }", "package p; class B {}",
                "package p; class C {}");

        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testProtectedMemberIsCountedOnceForASubclassOfItsOwnPackage() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR,
                "package p; public class A { protected int x; }", "package p; class B extends A {}",
                "package q; class C extends p.A {}", "package q; class D {}");

        // 4 classes, denominator 3. Viewers of x: B (package and subclass, once) and C (subclass): 2. (3 - 2) / 3
        assertEquals(1.0 / 3.0, values.get("project"), 1e-9);
    }

    public void testMethodInheritanceFactorDoesNotInheritConstructors() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public class Base { public Base() {} public void a() {} }",
                "public class Sub extends Base { public Sub() {} }");

        // Constructors are never inherited, but the own ones are declared methods, as before: Base has 2 available,
        // Sub its constructor and the inherited a(). Inherited 1 of 4 (before the Base constructor was inherited too:
        // 2 of 5)
        assertEquals(1.0 / 4.0, values.get("project"), 1e-9);
    }

    public void testMethodInheritanceFactorDoesNotInheritStaticInterfaceMethods() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { static void s() {} void a(); }",
                "public abstract class C implements I {}");

        // I: s, a (2 available). C: only the inherited a (1 available, 1 inherited); s is not inherited. 1/3
        assertEquals(1.0 / 3.0, values.get("project"), 1e-9);
    }

    public void testMethodInheritanceFactorIgnoresTheImplicitMethodsOfEnums() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public interface I { default void d() {} }",
                "public enum E implements I { X }");

        // I: d (1 available). E: the inherited d (1 available, 1 inherited); values() and valueOf() are implicit and
        // do not count. 1/2; were they counted as declared methods of E, 1/4
        assertEquals(1.0 / 2.0, values.get("project"), 1e-9);
    }

    public void testNumTestCasesCountsAClassThatOnlyInheritsItsTests() {
        final Map<String, Double> values = calculate(ProjectMetrics.NUM_TEST_CASES,
                "package org.junit.jupiter.api; public @interface Test {}",
                "package p; public abstract class Base { @org.junit.jupiter.api.Test void a() {} }",
                "package p; public class T extends Base {}",
                "package p; public class Plain {}");

        // Base and T are test cases; Plain is not
        assertEquals(2.0, values.get("project"), 1e-9);
    }

    // PF = overrides / potentials. For each non-constructor, non-static, non-private, non-final method m declared in a
    // class X: if every super method of m is compiled or outside the analysed scope, potentials += sub(X), the number
    // of non-interface subclasses of X inside the scope; otherwise, if X is not an interface, overrides += 1.

    public void testPolymorphismFactorTreatsSuperMethodsOutsideTheScopeAsLibraryMethods() {
        // A is outside the scope. B.m, B.k: their super methods A.m, A.k are outside -> potentials += sub(B) = |{C}|
        // = 1 each; B.n: no super method -> potentials += 1. Overrides 0, potentials 3: PF = 0/3 = 0
        // (before: B.m and B.k counted as overrides and PF was 2/1 = 2.0)
        final double pf = polymorphismFactorOverScope(
                List.of("public class A { public void m() {} public void k() {} }"),
                "public class B extends A { public void m() {} public void k() {} public void n() {} }",
                "public class C extends B {}");

        assertEquals(0.0, pf, 1e-9);
    }

    // Guard test: it passes without the fix too. Java files under resource roots are not stub-indexed in the fixture,
    // so R is never found as an inheritor and only this "not counted" outcome is observable (a super class under a
    // resource root cannot even be resolved, hence there is no test of the super method side).
    public void testPolymorphismFactorDoesNotCountSubclassesUnderResourceRoots() {
        // sub(A) = |{B}| = 1 and A.m adds 1 potential, B.m is 1 override. PF = 1/1 = 1
        underResourceRoot("tpl/R.java", "package tpl; public class R extends p.A {}", res -> {
            final List<PsiFile> files = List.of(
                    myFixture.addClass("package p; public class A { public void m() {} }").getContainingFile(),
                    myFixture.addClass("package p; public class B extends A { public void m() {} }")
                            .getContainingFile());

            assertEquals(1.0, calculate(ProjectMetrics.POLYMORPHISM_FACTOR, files).get("project"), 1e-9);
        });
    }

    public void testPolymorphismFactorOfTheProbeWithEverythingInTheScope() {
        // Guard: the same code as above with A in the scope. A.m, A.k -> potentials += sub(A) = |{B, C}| = 2 each;
        // B.m, B.k override A.m, A.k (in the scope) -> overrides 2; B.n -> potentials += sub(B) = 1.
        // PF = 2 / (2 + 2 + 1) = 0.4
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                "public class A { public void m() {} public void k() {} }",
                "public class B extends A { public void m() {} public void k() {} public void n() {} }",
                "public class C extends B {}");

        assertEquals(0.4, values.get("project"), 1e-9);
    }

    public void testPolymorphismFactorNeverExceedsOneWithAnOverrideChainOnAPartialScope() {
        // A is outside the scope. B.m: A.m is outside -> potentials += sub(B) = |{C, D}| = 2; B.n -> potentials += 2;
        // C.m overrides B.m and D.m overrides C.m (both in the scope) -> overrides 2. PF = 2/4 = 0.5
        // (before: B.m, C.m and D.m were overrides, only B.n added potentials: PF = 3/2 = 1.5)
        final double pf = polymorphismFactorOverScope(
                List.of("public class A { public void m() {} }"),
                "public class B extends A { public void m() {} public void n() {} }",
                "public class C extends B { public void m() {} }",
                "public class D extends C { public void m() {} }");

        assertEquals(0.5, pf, 1e-9);
    }

    public void testPolymorphismFactorOverridingOnlyMethodsOutsideTheScopeIsLikeOverridingLibraryMethods() {
        // A is outside the scope. B.m: A.m is outside -> potentials += sub(B) = |{C, D}| = 2; B.n -> potentials += 2.
        // Overrides 0: PF = 0/4 = 0, as if A were a library class (before: B.m was an override, PF = 1/2 = 0.5)
        final double pf = polymorphismFactorOverScope(
                List.of("public class A { public void m() {} }"),
                "public class B extends A { public void m() {} public void n() {} }",
                "public class C extends B {}",
                "public class D extends B {}");

        assertEquals(0.0, pf, 1e-9);
    }

    public void testPolymorphismFactorOnlyCountsSubclassesOfTheScope() {
        // C is outside the scope. A.m -> potentials += sub(A) = |{B}| = 1 (C is not counted); B.m overrides A.m
        // -> overrides 1. PF = 1/1 = 1 (before: sub(A) = |{B, C}| = 2, PF = 1/2 = 0.5)
        final double pf = polymorphismFactorOverScope(
                List.of("public class C extends A {}"),
                "public class A { public void m() {} }",
                "public class B extends A { public void m() {} }");

        assertEquals(1.0, pf, 1e-9);
    }

    public void testPolymorphismFactorCountsKotlinSuperMethods() {
        // Everything in the scope, and the Kotlin class A counts as a Java class does. A.m and A.k could be overridden
        // in B and in C -> potentials += 2 each; B.n -> potentials += sub(B) = |{C}| = 1. B.m and B.k override
        // methods of A, a class of the analysis: overrides 2. PF = 2/5 = 0.4
        // (before: A was a library class, B.m and B.k added 1 potential each and PF was 0/3 = 0)
        final List<PsiFile> files = List.of(
                myFixture.addFileToProject("A.kt", "open class A { open fun m() {}; open fun k() {} }"),
                myFixture.addClass("public class B extends A { public void m() {} public void k() {}"
                        + " public void n() {} }").getContainingFile(),
                myFixture.addClass("public class C extends B {}").getContainingFile());

        assertEquals(0.4, calculate(ProjectMetrics.POLYMORPHISM_FACTOR, files).get("project"), 1e-9);
    }

    // The outside sources are part of the project but not of the analysis scope, which holds only the inside ones
    private double polymorphismFactorOverScope(List<String> outsideSources, String... insideSources) {
        for (String source : outsideSources) {
            myFixture.addClass(source);
        }
        final List<PsiFile> files = new ArrayList<>();
        for (String source : insideSources) {
            files.add(myFixture.addClass(source).getContainingFile());
        }
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                new AnalysisScope(getProject(), files.stream().map(PsiFile::getVirtualFile).toList()), files);
        return values.get("project");
    }

    public void testMethodHidingFactorOnlyCountsSubclassesOfTheScope() {
        // C is outside the scope and L is local. numClasses = 2 (A, B), numMethods = 1, denominator = 1.
        // A.m is protected: visibility += sub(A) = |{B}| = 1. MHF = (1 - 1)/1 = 0
        // (before: sub(A) counted C and L, and MHF was -1 or less)
        final double mhf = hidingFactorOverScope(ProjectMetrics.METHOD_HIDING_FACTOR,
                "public class A { protected void m() {} }");

        assertEquals(0.0, mhf, 1e-9);
    }

    public void testAttributeHidingFactorOnlyCountsSubclassesOfTheScope() {
        // The same as above with a protected field: AHF = (1 - 1)/1 = 0 (before: -1 or less)
        final double ahf = hidingFactorOverScope(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR,
                "public class A { protected int p; }");

        assertEquals(0.0, ahf, 1e-9);
    }

    private double hidingFactorOverScope(Metric metric, String sourceOfA) {
        myFixture.addClass("public class C extends A {}");
        final List<PsiFile> files = List.of(
                myFixture.addClass(sourceOfA).getContainingFile(),
                myFixture.addClass("public class B extends A { { class L extends A {} } }").getContainingFile());
        return calculate(metric,
                new AnalysisScope(getProject(), files.stream().map(PsiFile::getVirtualFile).toList()), files)
                .get("project");
    }

    public void testAttributeInheritanceFactorIgnoresFieldsOfLibraryClasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                "public abstract class A extends java.util.AbstractList<String> { int own; }");

        // modCount, protected in AbstractList, is not counted
        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testAttributeInheritanceFactorCountsFieldsOfProjectClasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                "public class Base { protected int shared; private int hidden; }",
                "public class Sub extends Base { int own; }");

        // Base: shared, hidden; Sub: own and the inherited shared
        assertEquals(1.0 / 4.0, values.get("project"), 1e-9);
    }

    public void testAttributeInheritanceFactorLeavesOutAFieldHiddenByTheClass() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                "public class Base { protected int a; }",
                "public class Sub extends Base { int a; }");

        // Base: a; Sub: its own a, which hides the one of Base (JLS 8.3)
        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testAttributeInheritanceFactorLeavesOutAFieldHiddenByANearerAncestor() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                "public class Base { protected int a; protected int b; protected int c; }",
                "public class Mid extends Base { protected String a; private int b; }",
                "public class Sub extends Mid {}");

        // Base: 3; Mid: its a and b, and the c of Base (1 inherited); Sub: the a of Mid and the c of Base (2 inherited),
        // not the a and the b that Mid hides, though its own b is private. 3/8
        assertEquals(3.0 / 8.0, values.get("project"), 1e-9);
    }

    public void testAttributeInheritanceFactorKeepsTheConstantsOfTwoInterfaces() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                "public interface I { int X = 1; }",
                "public interface J { int X = 2; }",
                "public class C implements I, J {}");

        // I and J: X each; C: both, neither hides the other (JLS 8.3.3.3). 2/4
        assertEquals(2.0 / 4.0, values.get("project"), 1e-9);
    }

    public void testAttributeInheritanceFactorCountsAFieldThatIsHiddenInOnlyOneOfItsPaths() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                "public interface I { int X = 1; int Y = 1; }",
                "public interface J extends I { int X = 2; }",
                "public class C implements J {}",
                "public class D implements J, I {}");

        // I: X and Y; J: its X and the Y of I (1 inherited); C: the X of J and the Y of I (2 inherited); D: the same and
        // the X of I, which it also extends without going through J (3 inherited), each field once. 6/9
        assertEquals(6.0 / 9.0, values.get("project"), 1e-9);
    }

    public void testMethodInheritanceFactorCountsOnlyNonOverriddenProjectMethods() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public class Base { public void a() {} public void b() {} private void p() {} }",
                "public class Sub extends Base { public void a() {} public void c() {} }");

        // Base: a, b, p; Sub: a, c and the inherited b
        assertEquals(1.0 / 6.0, values.get("project"), 1e-9);
    }

    public void testAttributeInheritanceFactorIgnoresTypeParameters() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                "public class Base { protected int f; }",
                "public class Repo<T extends Base> {}");

        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testMethodInheritanceFactorIgnoresTypeParameters() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public class Base { public void a() {} }",
                "public class Repo<T extends Base> {}");

        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testAttributeInheritanceFactorIgnoresAnonymousClasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR,
                "public class Base { protected int f; void m() { new Base() {}; } }");

        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testMethodInheritanceFactorIgnoresAnonymousClasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public class Base { public void a() {} void m() { new Base() {}; } }");

        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testAttributeHidingFactorIgnoresTypeParameters() {
        final Map<String, Double> values = calculate(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR,
                "package p; public class A { protected int p; }",
                "package q; public class C extends p.A {}",
                "package q; public class B<T> {}");

        // only C sees the protected member (other package); the type parameter T is no class: (2 - 1) / 2
        assertEquals(0.5, values.get("project"), 1e-9);
    }

    public void testMethodHidingFactorIgnoresTypeParameters() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_HIDING_FACTOR,
                "package p; public class A { protected void m() {} }",
                "package q; public class C extends p.A {}",
                "package q; public class B<T> {}");

        // only C sees the protected member (other package); the type parameter T is no class: (2 - 1) / 2
        assertEquals(0.5, values.get("project"), 1e-9);
    }

    // Who sees a member of a protected nested class: the package of the class and, for a public member, the subclasses of
    // the class that contains it; for a protected one, those of its own class
    public void testHidingFactorsOfTheMembersOfAProtectedNestedClass() {
        // 5 classes: A, A.N, S, U and V, two of them in the package; each member can be seen by 4 others
        assertHidingFactorsOfAProtectedNestedClass("h0", "private", 0);
        // A, of the package
        assertHidingFactorsOfAProtectedNestedClass("h1", "", 1);
        // A, and S and U, which extend A in another package; not V, which extends nothing
        assertHidingFactorsOfAProtectedNestedClass("h2", "public", 3);
        // A; nothing extends A.N
        assertHidingFactorsOfAProtectedNestedClass("h3", "protected", 1);
    }

    private void assertHidingFactorsOfAProtectedNestedClass(String pkg, String access, int visibleFrom) {
        final List<PsiFile> files = addClasses(
                "package " + pkg + ".p; public class A { protected static class N { "
                        + access + " int f; " + access + " void m() {} } }",
                "package " + pkg + ".q; public class S extends " + pkg + ".p.A {}",
                "package " + pkg + ".q; public class U extends S {}",
                "package " + pkg + ".q; public class V {}");
        final double hidden = (4.0 - visibleFrom) / 4.0;
        assertEquals("ahf " + access, hidden,
                calculate(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, files).get("project"), 1e-9);
        assertEquals("mhf " + access, hidden,
                calculate(ProjectMetrics.METHOD_HIDING_FACTOR, files).get("project"), 1e-9);
    }

    public void testAMemberOfAProtectedNestedInterfaceIsAsVisibleAsTheInterface() {
        final List<PsiFile> files = addClasses(
                "package p; public class A { protected interface N { int F = 1; void m(); } }",
                "package q; public class S extends p.A {}",
                "package q; public class V {}");
        // 4 classes; A and S see them: (3 - 2) / 3
        assertEquals(1.0 / 3.0, calculate(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, files).get("project"), 1e-9);
        assertEquals(1.0 / 3.0, calculate(ProjectMetrics.METHOD_HIDING_FACTOR, files).get("project"), 1e-9);
    }

    public void testAProtectedMemberOfAProtectedNestedClassIsSeenByTheSubclassesOfItsOwnClass() {
        final List<PsiFile> files = addClasses(
                "package p; public class A { protected static class N { protected int f; } }",
                "package q; public class S extends p.A { static class M extends N {} }",
                "package q; public class T extends p.A {}");
        // 5 classes; A, of the package, and S.M, the subclass of A.N: (4 - 2) / 4
        assertEquals(2.0 / 4.0, calculate(ProjectMetrics.ATTRIBUTE_HIDING_FACTOR, files).get("project"), 1e-9);
    }

    public void testLinesOfCodePerPackageAndModuleCountWholeFiles() {
        final List<PsiFile> files = List.of(myFixture.addClass(COMMENTED_CLASS).getContainingFile());

        assertEquals(5.0, calculate(PackageMetrics.LINES_OF_CODE, files).get("p"));
        assertEquals(5.0, calculate(ModuleMetrics.LINES_OF_CODE, files).get(getModule().getName()));
    }

    public void testTestAssertsInChainedCallsAndLambdasCountForProjectLikeModule() {
        final List<PsiFile> files = List.of(
                myFixture.addClass("package org.junit.jupiter.api; public @interface Test {}").getContainingFile(),
                myFixture.addClass("""
                        package p;
                        public class T {
                            @org.junit.jupiter.api.Test
                            void t() {
                                assertThat(1).isEqualTo(1);
                                java.util.List.of(1).forEach(e -> assertTrue(e > 0));
                            }
                            static Check assertThat(int value) { return new Check(); }
                            static void assertTrue(boolean condition) {}
                            static class Check { void isEqualTo(int expected) {} }
                        }
                        """).getContainingFile());

        assertEquals(2.0, calculate(ProjectMetrics.NUM_TEST_ASSERTS, files).get("project"));
        assertEquals(2.0, calculate(ModuleMetrics.NUM_TEST_ASSERTS, files).get(getModule().getName()));
    }

    // the methods of an anonymous class declared in a method are part of it, at both levels
    public void testProjectCountsTheMethodRowsLikeModule() {
        final List<PsiFile> files = List.of(myFixture.addClass(
                "package p; public class A { void m() { new Runnable() { public void run() {} }; }"
                        + " static class N { void n() {} } }")
                .getContainingFile());

        assertEquals(2.0, calculate(ProjectMetrics.NUM_METHODS, files).get("project"));
        assertEquals(2.0, calculate(ModuleMetrics.NUM_METHODS, files).get(getModule().getName()));
    }

    public void testProjectJavadocCoverageCountsNestedClasses() {
        final List<PsiFile> files = List.of(myFixture.addClass(
                "package q; /** d */ public class B { static class C {} }").getContainingFile());

        assertEquals(0.5, calculate(ProjectMetrics.PERCENT_CLASSES_JAVADOCED, files).get("project"), 1e-9);
        assertEquals(0.5, calculate(PackageMetrics.PERCENT_CLASSES_JAVADOCED, files).get("q"), 1e-9);
    }

    public void testProjectJavadocCoverageIgnoresMembersOfAnonymousClasses() {
        final List<PsiFile> files = List.of(myFixture.addClass(
                "package p; public class A { /** d */ int f; int g; /** d */ void m() {"
                        + " new Runnable() { int x; public void run() {} }; class L { int y; void z() {} } }"
                        + " void n() {} static class N { /** d */ int h; } }").getContainingFile());

        final String module = getModule().getName();
        assertEquals(0.5, calculate(ProjectMetrics.PERCENT_METHODS_JAVADOCED, files).get("project"), 1e-9);
        assertEquals(0.5, calculate(ModuleMetrics.PERCENT_METHODS_JAVADOCED, files).get(module), 1e-9);
        assertEquals(2.0 / 3, calculate(ProjectMetrics.PERCENT_FIELDS_JAVADOCED, files).get("project"), 1e-9);
        assertEquals(2.0 / 3, calculate(ModuleMetrics.PERCENT_FIELDS_JAVADOCED, files).get(module), 1e-9);
    }

    // Before the project calculators called super, the bodies of methods and field initializers were skipped, so
    // the named classes inside them were missed: the project gave 0.2 for fields instead of 1/6
    public void testProjectJavadocCoverageSeesNamedClassesInsideAnonymousAndLocalClasses() {
        final List<PsiFile> files = List.of(myFixture.addClass(
                "package p; public class A { /** d */ int f; int g;"
                        + " Runnable r = new Runnable() { class Holder { int held; /** d */ void hold() {} }"
                        + " public void run() {} };"
                        + " void m() { new Object() { class Step { int s; void go() {} } };"
                        + " class Local { class In { int i; void in() {} } } } }").getContainingFile());

        final String module = getModule().getName();
        assertEquals(1.0 / 6, calculate(ProjectMetrics.PERCENT_FIELDS_JAVADOCED, files).get("project"), 1e-9);
        assertEquals(1.0 / 6, calculate(ModuleMetrics.PERCENT_FIELDS_JAVADOCED, files).get(module), 1e-9);
        assertEquals(0.25, calculate(ProjectMetrics.PERCENT_METHODS_JAVADOCED, files).get("project"), 1e-9);
        assertEquals(0.25, calculate(ModuleMetrics.PERCENT_METHODS_JAVADOCED, files).get(module), 1e-9);
    }

    // A named class declared in an anonymous or a local class is neither anonymous nor local: it counts as a class,
    // as its fields and methods do in the test above, though it has no row of its own. A, Holder and In count, the
    // anonymous class and Local do not: 2 of 3. The help of the metric names only the anonymous classes as left out,
    // while a local class such as Local is left out too
    public void testProjectJavadocClassCoverageCountsNamedClassesInsideAnonymousAndLocalClasses() {
        final List<PsiFile> files = List.of(myFixture.addClass(
                "package p; /** d */ public class A {"
                        + " Runnable r = new Runnable() { /** d */ class Holder { } public void run() { } };"
                        + " void m() { class Local { class In { } } } }").getContainingFile());

        assertEquals(2.0 / 3, calculate(ProjectMetrics.PERCENT_CLASSES_JAVADOCED, files).get("project"), 1e-9);
        assertEquals(2.0 / 3, calculate(ModuleMetrics.PERCENT_CLASSES_JAVADOCED, files).get(getModule().getName()),
                1e-9);
        assertEquals(2.0 / 3, calculate(PackageMetrics.PERCENT_CLASSES_JAVADOCED, files).get("p"), 1e-9);
    }

    public void testModuleRatioWithoutDenominatorHasNoValue() {
        final List<PsiFile> files = List.of(myFixture.addClass("package p; public class A { void m() {} }")
                .getContainingFile());

        final Double value = calculate(ModuleMetrics.PERCENT_FIELDS_JAVADOCED, files).get(getModule().getName());
        assertTrue(Double.isNaN(value));
    }

    public void testFileTypeRatioWithoutDenominatorHasNoValue() {
        final List<PsiFile> files = List.of(myFixture.configureByText("Empty.java", ""));

        final Double value = calculate(FileTypeMetrics.COMMENT_RATIO, files).get("JAVA");
        assertTrue(Double.isNaN(value));
    }

    public void testTestRatioIgnoresFilesOutsideSourceRoots() throws IOException {
        VirtualFile testRoot = null;
        File docsDir = null;
        VirtualFile docs = null;
        try {
            testRoot = myFixture.getTempDirFixture().findOrCreateDir("tests");
            PsiTestUtil.addSourceRoot(getModule(), testRoot, true);
            // A real directory outside the in-memory source root, added as a separate content root
            docsDir = FileUtil.createTempDirectory("stau-docs", null);
            docs = LocalFileSystem.getInstance().refreshAndFindFileByIoFile(docsDir);
            assertNotNull(docs);
            PsiTestUtil.addContentRoot(getModule(), docs);
            final VirtualFile docsRoot = docs;
            final List<PsiFile> files = new ArrayList<>();
            files.add(myFixture.addFileToProject("p/A.java", "package p; public class A {}"));
            files.add(myFixture.addFileToProject("tests/t/ATest.java", "package t; public class ATest {}"));
            final VirtualFile notesFile = WriteAction.compute(() -> {
                final VirtualFile created = docsRoot.createChildData(this, "notes.txt");
                VfsUtil.saveText(created, "one\ntwo\nthree\nfour\n");
                return created;
            });
            final PsiFile notes = PsiManager.getInstance(getProject()).findFile(notesFile);
            files.add(notes);

            final ProjectFileIndex index = ProjectFileIndex.getInstance(getProject());
            assertTrue(index.isInContent(notes.getVirtualFile()));
            assertFalse(index.isInSourceContent(notes.getVirtualFile()));

            assertEquals(0.5, calculate(ProjectMetrics.TEST_RATIO, files).get("project"), 1e-9);
            assertEquals(0.5, calculate(stau.metro.metrics.modules.ModuleMetrics.TEST_RATIO, files)
                    .get(getModule().getName()), 1e-9);
        } finally {
            if (docs != null) {
                PsiTestUtil.removeContentEntry(getModule(), docs);
            }
            if (testRoot != null) {
                PsiTestUtil.removeSourceRoot(getModule(), testRoot);
            }
            if (docsDir != null) {
                FileUtil.delete(docsDir);
            }
        }
    }

    public void testResourceRootsAreNotProductionOrTestCode() throws IOException {
        final VirtualFile testRoot = myFixture.getTempDirFixture().findOrCreateDir("tests");
        final VirtualFile resources = myFixture.getTempDirFixture().findOrCreateDir("resources");
        final VirtualFile testResources = myFixture.getTempDirFixture().findOrCreateDir("testResources");
        PsiTestUtil.addSourceRoot(getModule(), testRoot, true);
        PsiTestUtil.addSourceRoot(getModule(), resources, JavaResourceRootType.RESOURCE);
        PsiTestUtil.addSourceRoot(getModule(), testResources, JavaResourceRootType.TEST_RESOURCE);
        try {
            final List<PsiFile> files = new ArrayList<>();
            files.add(myFixture.addFileToProject("p/A.java", "package p;\npublic class A {\n}\n"));
            files.add(myFixture.addFileToProject("tests/t/ATest.java", "package t;\npublic class ATest {\n}\n"));
            files.add(myFixture.addFileToProject("resources/app.yml", "a: 1\nb: 2\nc: 3\nd: 4\n"));
            files.add(myFixture.addFileToProject("testResources/data.json", "{\n\"a\": 1\n}\n"));

            final String module = getModule().getName();
            // three lines of production code and three of test code; the resource files count in neither
            assertEquals(3.0, calculate(stau.metro.metrics.modules.ModuleMetrics.LINES_OF_PRODUCT_CODE,
                    files).get(module), 1e-9);
            assertEquals(3.0, calculate(ProjectMetrics.LINES_OF_PRODUCT_CODE, files).get("project"), 1e-9);
            assertEquals(3.0, calculate(stau.metro.metrics.modules.ModuleMetrics.LINES_OF_TEST_CODE,
                    files).get(module), 1e-9);
            assertEquals(0.5, calculate(stau.metro.metrics.modules.ModuleMetrics.TEST_RATIO, files)
                    .get(module), 1e-9);
            assertEquals(0.5, calculate(ProjectMetrics.TEST_RATIO, files).get("project"), 1e-9);
        } finally {
            PsiTestUtil.removeSourceRoot(getModule(), testResources);
            PsiTestUtil.removeSourceRoot(getModule(), resources);
            PsiTestUtil.removeSourceRoot(getModule(), testRoot);
        }
    }

    // A Gradle script in the root of a module, in the content and outside the sources, or a package with resources only:
    // a row for them would have no value
    public void testAFileThatIsNeitherTestNorProductionCodeHasNoRowInTheTestRatio() throws IOException {
        final VirtualFile resources = myFixture.getTempDirFixture().findOrCreateDir("resources");
        PsiTestUtil.addSourceRoot(getModule(), resources, JavaResourceRootType.RESOURCE);
        try {
            final PsiFile notCode = myFixture.addFileToProject("resources/r/app.xml", "<a/>\n");
            final PsiFile code = myFixture.addFileToProject("p/A.java", "package p;\npublic class A {\n}\n");
            final String module = getModule().getName();

            assertEquals(Map.of(), calculate(PackageMetrics.TEST_RATIO, List.of(notCode)));
            assertEquals(Map.of(), calculate(ModuleMetrics.TEST_RATIO, List.of(notCode)));
            assertEquals(Map.of("p", 0.0), calculate(PackageMetrics.TEST_RATIO, List.of(notCode, code)));
            assertEquals(Map.of(module, 0.0), calculate(ModuleMetrics.TEST_RATIO, List.of(notCode, code)));
        } finally {
            PsiTestUtil.removeSourceRoot(getModule(), resources);
        }
    }

    public void testAnAnonymousSubclassDoesNotStopAClassFromBeingALeaf() {
        final List<PsiFile> files = addClasses("class A {}", "class B { Object o = new A() {}; }");
        // A, B and the anonymous class itself
        assertEquals(3.0, calculate(ProjectMetrics.NUM_LEAF_CLASSES, files).get("project"));
    }

    public void testASubclassOutsideTheScopeDoesNotStopAClassFromBeingALeaf() {
        myFixture.addClass("class C extends A {}"); // outside the scope
        final List<PsiFile> files = addClasses("class A {}");
        assertEquals(1.0, calculate(ProjectMetrics.NUM_LEAF_CLASSES, scopeOf(files), files).get("project"));
    }

    public void testALocalSubclassDoesNotStopAClassFromBeingALeaf() {
        final List<PsiFile> files = addClasses("class A {}", "class B { void f() { class L extends A {} } }");
        // A, B and the local class itself
        assertEquals(3.0, calculate(ProjectMetrics.NUM_LEAF_CLASSES, files).get("project"));
    }

    public void testAnEnumWithConstantBodiesIsALeaf() {
        // the enum counts, the body of the constant does not
        assertEquals(1.0, calculate(ProjectMetrics.NUM_LEAF_CLASSES, "enum E { X { }, Y }").get("project"));
    }

    // Characterization of the row-based aggregates (clean-up batch A): two file types, a package with only tests, a
    // mixed one and a class in the default package. Fixes today's values so that a refactor cannot change them.
    public void testFileTypeAndTestRatioAndEncapsulationValuesOfAMixedProject() {
        underTestRoot(() -> {
            final List<PsiFile> files = new ArrayList<>();
            files.add(myFixture.addFileToProject("p/A.java",
                    "package p;\n// note\npublic class A {\n    int x; // trailing\n    q.B b;\n}\n"));
            files.add(myFixture.addFileToProject("q/B.java", "package q;\npublic class B {\n}\n"));
            files.add(myFixture.addFileToProject("D.java", "public class D {\n    // todo\n}\n"));
            files.add(myFixture.addFileToProject("tests/p/ATest.java", "package p;\npublic class ATest {\n}\n"));
            files.add(myFixture.addFileToProject("tests/t/UTest.java",
                    "package t;\npublic class UTest {\n    p.A a;\n}\n"));
            files.add(myFixture.addFileToProject("p/notes.xml", "<a>\n  <!-- c -->\n  <b/>\n</a>\n"));

            final String module = getModule().getName();
            final StringBuilder dump = new StringBuilder();
            for (final Metric metric : List.of(FileTypeMetrics.NUM_FILES, FileTypeMetrics.LINES_OF_CODE,
                    FileTypeMetrics.NON_COMMENT_LINES_OF_CODE, FileTypeMetrics.COMMENT_LINES_OF_CODE,
                    FileTypeMetrics.COMMENT_RATIO, FileTypeMetrics.TODO_COMMENT_COUNT, PackageMetrics.TEST_RATIO,
                    PackageMetrics.ENCAPSULATION_RATIO, ModuleMetrics.TEST_RATIO, ModuleMetrics.ENCAPSULATION_RATIO)) {
                dump.append(metric.getId()).append(' ').append(new TreeMap<>(calculate(metric, files)))
                        .append('\n');
            }
            assertEquals("""
                    filetype.files {JAVA=5.0, XML=1.0}
                    filetype.loc {JAVA=19.0, XML=4.0}
                    filetype.ncloc {JAVA=17.0, XML=3.0}
                    filetype.cloc {JAVA=3.0, XML=1.0}
                    filetype.comment-ratio {JAVA=0.15789473684210525, XML=0.25}
                    filetype.todo-comments {JAVA=1.0, XML=0.0}
                    package.test-ratio {<default>=0.0, p=0.23076923076923078, q=0.0, t=1.0}
                    package.encapsulation-ratio {<default>=1.0, p=1.0, q=0.0}
                    module.test-ratio {MODULE=0.30434782608695654}
                    module.encapsulation-ratio {MODULE=1.0}
                    """, dump.toString().replace(module, "MODULE"));
        });
    }

    public void testMethodInheritanceFactorInheritsStaticMethodsOfSuperclasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR,
                "public class Base { public static void s() {} public void a() {} private static void p() {} }",
                "public class Sub extends Base {}");

        // Base: s, a, p (3). Sub inherits s and a, not p: 2 of 5
        assertEquals(2.0 / 5.0, values.get("project"), 1e-9);
    }

    public void testPolymorphismFactorCountsAnonymousSubclassesAsSubclasses() {
        final Map<String, Double> values = calculate(ProjectMetrics.POLYMORPHISM_FACTOR,
                "public class A { public void m() {} }",
                "public class B { Object o = new A() {}; }");

        // A.m could be overridden in the anonymous subclass
        assertEquals(0.0, values.get("project"), 1e-9);
    }

    public void testEncapsulationRatioCountsMemberClassesOfAnonymousClasses() {
        final Map<String, Double> values = calculate(PackageMetrics.ENCAPSULATION_RATIO,
                "package p; public class A { Object o = new Object() { class M {} }; void m() { class L {} } }",
                "package q; public class U { p.A a; }");

        // A (used from q) and M count, M as encapsulated; the local class L does not: 1 of 2
        assertEquals(0.5, values.get("p"), 1e-9);
    }

    public void testMembersWithPackageAccessAreInheritedInTheirPackageOnly() {
        final List<PsiFile> files = addClasses(
                "package q; public class Base { void hook() {} static void s() {} int field; }",
                "package q; public class Near extends Base {}",
                "package p; public class Far extends q.Base {}");

        // Base: hook and s; Near: both inherited; Far: none. The field alike
        assertEquals(2.0 / 4.0, calculate(ProjectMetrics.METHOD_INHERITANCE_FACTOR, files).get("project"), 1e-9);
        assertEquals(1.0 / 2.0, calculate(ProjectMetrics.ATTRIBUTE_INHERITANCE_FACTOR, files).get("project"), 1e-9);
    }

    public void testPolymorphismFactorSharesTheSearchesOfInheritorsWithTheOtherMetrics() {
        final List<PsiFile> files = addClasses(
                "public class A { public void m() {} public void n() {} }",
                "public class B extends A { public void m() {} Object o = new A() {};"
                        + " void f() { class L extends A {} } }",
                "public enum E { X { }, Y; public void g() {} }");
        final RunContext context = new SimpleRunContext(getProject(), new AnalysisScope(getProject()));
        final RecordingResultSink sink = new RecordingResultSink();
        final List<MetricPass> passes =
                List.of(MetricPass.of(ProjectMetrics.POLYMORPHISM_FACTOR), MetricPass.of(ClassMetrics.NUM_CHILDREN));
        passes.forEach(pass -> pass.prepare(context));
        passes.forEach(pass -> pass.begin(sink, context));
        for (PsiFile file : files) {
            passes.forEach(pass -> pass.processFile(file, FileElements.of(file)));
        }
        passes.forEach(MetricPass::end);

        // B.m overrides; A.m and A.n could be overridden in B, the anonymous class and L, E.g in the body of X, and
        // B.f in none: 1 of 7
        assertEquals(1.0 / 7.0, sink.getValues().get("project"), 1e-9);
        assertEquals(1.0, sink.getValues().get("A"));
        // A, B and E, once each
        assertEquals(3, context.get(InheritorMap.INPUT).searches());
    }
}
