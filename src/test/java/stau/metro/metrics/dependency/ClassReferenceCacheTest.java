package stau.metro.metrics.dependency;

import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiClass;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.IndexingTestUtil;
import com.intellij.testFramework.LightProjectDescriptor;
import com.intellij.testFramework.VfsTestUtil;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import org.jetbrains.annotations.NotNull;
import stau.metro.testutil.ExtraModulesDescriptor;

import java.lang.reflect.Field;

public class ClassReferenceCacheTest extends LightJavaCodeInsightFixtureTestCase {

    private static final String LIB = "lib";
    private static final String LIB_SRC = "lib_src";
    private static final LightProjectDescriptor TWO_MODULES = new ExtraModulesDescriptor(LIB);

    private VirtualFile libSrc;

    @Override
    protected @NotNull LightProjectDescriptor getProjectDescriptor() {
        return TWO_MODULES;
    }

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        libSrc = VirtualFileManager.getInstance().findFileByUrl("temp:///" + LIB_SRC);
    }

    @Override
    protected void tearDown() throws Exception {
        try {
            // the temp dir fixture only cleans temp:///src
            ExtraModulesDescriptor.deleteChildren(this, libSrc);
        } catch (Throwable e) {
            addSuppressedException(e);
        } finally {
            super.tearDown();
        }
    }

    private PsiClass classNamed(String name) {
        return JavaPsiFacade.getInstance(getProject()).findClass(name, GlobalSearchScope.allScope(getProject()));
    }

    // ReferencesSearch may call the processor from several threads and in any order, so the early stop is checked
    // with many references to the same class: only the few already in flight may be read after the first match. They
    // grow with the threads of the search, so the references grow with the processors
    public void testOneSearchPerClassStopsAsSoonAsBothAnswersAreKnown() {
        final int users = Math.max(60, 4 * Runtime.getRuntime().availableProcessors());
        VfsTestUtil.createFile(libSrc, "l/A.java", "package l; public class A {}");
        for (int i = 0; i < users; i++) {
            myFixture.addFileToProject("x/B" + i + ".java", "package x; class B" + i + " { l.A a; }");
        }
        VfsTestUtil.createFile(libSrc, "l/E.java", "package l; public class E {}");
        VfsTestUtil.createFile(libSrc, "l/F.java", "package l; class F { E e1; E e2; }");
        VfsTestUtil.createFile(libSrc, "l/G.java", "package l; public class G {}");
        VfsTestUtil.createFile(libSrc, "l/sub/H.java", "package l.sub; class H { l.G g; }");

        IndexingTestUtil.waitUntilIndexesAreReady(getProject());
        final ClassReferenceCache cache = new ClassReferenceCache();

        // another package and another module: the search stops long before the last of the references
        assertTrue(cache.isUsedOutsideItsPackage(classNamed("l.A")));
        final int forA = cache.referencesProcessed();
        assertTrue("reads for A: " + forA, forA >= 1 && forA < users / 2);
        // both answers are known: no second search
        assertTrue(cache.isUsedOutsideItsModule(classNamed("l.A")));
        assertEquals(forA, cache.referencesProcessed());

        // used only by its own package and module: it goes through both references of F, whatever the order
        assertFalse(cache.isUsedOutsideItsPackage(classNamed("l.E")));
        assertFalse(cache.isUsedOutsideItsModule(classNamed("l.E")));
        assertEquals(forA + 2, cache.referencesProcessed());

        // another package of the same module: its only reference
        assertTrue(cache.isUsedOutsideItsPackage(classNamed("l.G")));
        assertFalse(cache.isUsedOutsideItsModule(classNamed("l.G")));
        // the package search stops at its only reference, so the module answer needs a search of its own
        assertEquals(forA + 4, cache.referencesProcessed());
    }

    // with a single module the answer about the module never ends the search: the package one must
    public void testThePackageSearchStopsAtTheFirstUseFromAnotherPackageOfTheSameModule() {
        final int users = Math.max(60, 4 * Runtime.getRuntime().availableProcessors());
        myFixture.addFileToProject("m/C.java", "package m; public class C {}");
        for (int i = 0; i < users; i++) {
            myFixture.addFileToProject("x/B" + i + ".java", "package x; class B" + i + " { m.C c; }");
        }
        final ClassReferenceCache cache = new ClassReferenceCache();

        assertTrue(cache.isUsedOutsideItsPackage(classNamed("m.C")));
        final int forC = cache.referencesProcessed();
        assertTrue("reads for C: " + forC, forC >= 1 && forC < users / 2);
        // the module answer is still unknown: its own search goes through every reference
        assertFalse(cache.isUsedOutsideItsModule(classNamed("m.C")));
        assertEquals(forC + users, cache.referencesProcessed());
        assertFalse(cache.isUsedOutsideItsModule(classNamed("m.C")));
        assertEquals(forC + users, cache.referencesProcessed());
    }

    public void testIgnoresReferencesFromJavadocAndImports() {
        myFixture.addFileToProject("m/D.java", "package m; public class D {}");
        myFixture.addFileToProject("x/U.java", "package x; import m.D; /** {@link m.D} */ class U {}");
        final ClassReferenceCache cache = new ClassReferenceCache();

        assertFalse(cache.isUsedOutsideItsPackage(classNamed("m.D")));
    }

    // a Kotlin import is no PsiImportStatementBase: the Kotlin support says that it names the class without using it
    public void testIgnoresAKotlinImportOfAJavaClass() {
        myFixture.addFileToProject("m/JD.java", "package m; public class JD {}");
        myFixture.addFileToProject("x/U.kt", "package x\nimport m.JD\nfun f() {}\n");
        final ClassReferenceCache cache = new ClassReferenceCache();

        assertFalse(cache.isUsedOutsideItsPackage(classNamed("m.JD")));
    }

    // the search finds the references to a Kotlin class from another module, and leaves out the import there too
    public void testAKotlinClassUsedFromAnotherModuleAndOneOnlyImported() {
        VfsTestUtil.createFile(libSrc, "l/KA.kt", "package l\nclass KA\nclass KB\n");
        myFixture.addFileToProject("x/UK.kt", "package x\nimport l.KB\nfun f(a: l.KA) {}\n");
        IndexingTestUtil.waitUntilIndexesAreReady(getProject());
        final ClassReferenceCache cache = new ClassReferenceCache();

        assertTrue(cache.isUsedOutsideItsModule(classNamed("l.KA")));
        assertFalse(cache.isUsedOutsideItsModule(classNamed("l.KB")));
    }

    // guard: the cache must not keep the references, which retain the AST of the files that make them
    public void testHoldsNoReferences() {
        for (final Field field : ClassReferenceCache.class.getDeclaredFields()) {
            assertFalse(field.toString(), field.getGenericType().getTypeName().contains("PsiReference"));
        }
    }
}
