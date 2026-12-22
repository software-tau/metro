package stau.metro.scope;

import com.intellij.analysis.AnalysisScope;
import com.intellij.analysis.JavaAnalysisScope;
import com.intellij.psi.JavaPsiFacade;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiPackage;
import com.intellij.psi.search.DelegatingGlobalSearchScope;
import com.intellij.psi.search.GlobalSearchScope;
import com.intellij.testFramework.fixtures.LightJavaCodeInsightFixtureTestCase;
import com.intellij.openapi.module.Module;
import com.intellij.openapi.vfs.VirtualFile;
import org.jetbrains.annotations.NotNull;
import stau.metro.i18n.StauLocale;
import stau.metro.testutil.FakeChangedFilesProvider;

import java.util.List;
import java.util.Locale;

/// MTR-36: the key of a scope is the same in every language of the IDE and tells apart what has the same name.
public class ScopeKeyTest extends LightJavaCodeInsightFixtureTestCase {

    private PsiFile a;
    private PsiFile b;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        a = myFixture.addFileToProject("m1/src/p/A.java", "package p; public class A { }");
        b = myFixture.addFileToProject("m2/src/p/B.java", "package p; public class B { }");
    }

    private String key(AnalysisScope scope) {
        return ScopeKey.of(scope);
    }

    public void testTheProjectScope() {
        assertEquals("project", key(new AnalysisScope(getProject())));
    }

    public void testAModuleIsKeyedByItsName() {
        final Module module = getModule();

        assertEquals("module:" + module.getName(), key(new AnalysisScope(module)));
        assertEquals("modules:" + module.getName(), key(new AnalysisScope(new Module[]{module})));
    }

    public void testADirectoryAndAFileAreKeyedByTheirPathInTheProject() {
        final PsiDirectory directory = a.getContainingDirectory();

        final String directoryKey = key(new AnalysisScope(directory));
        final String fileKey = key(new AnalysisScope(a));

        assertTrue(directoryKey, directoryKey.startsWith("directory:") && directoryKey.endsWith("m1/src/p"));
        assertTrue(fileKey, fileKey.startsWith("file:") && fileKey.endsWith("m1/src/p/A.java"));
        // relative to the project: the path in the file system, which can differ between machines, is not in the key
        assertFalse(directoryKey, directoryKey.contains("temp:"));
        assertFalse(directoryKey, directoryKey.contains("file:/"));
    }

    public void testTwoDirectoriesWithTheSameNameHaveDifferentKeys() {
        final PsiDirectory first = myFixture.addFileToProject("m1/src/Other.java", "class Other { }")
                .getContainingDirectory();
        final PsiDirectory second = myFixture.addFileToProject("m2/src/Other.java", "class Other { }")
                .getContainingDirectory();
        assertEquals(first.getName(), second.getName());

        assertFalse(key(new AnalysisScope(first)).equals(key(new AnalysisScope(second))));
    }

    public void testTheKeyDoesNotFollowTheDisplayedName() {
        final PsiDirectory directory = a.getContainingDirectory();
        final AnalysisScope english = new AnalysisScope(directory);
        final AnalysisScope spanish = new AnalysisScope(directory) {
            @Override
            public String getDisplayName() {
                return "Directorio 'm1/src/p'";
            }
        };

        assertFalse(english.getDisplayName().equals(spanish.getDisplayName()));
        assertEquals(key(english), key(spanish));
    }

    public void testAPackageIsKeyedByItsQualifiedName() {
        myFixture.addClass("package q.r; public class Q { }");
        final PsiPackage pack = JavaPsiFacade.getInstance(getProject()).findPackage("q.r");
        assertNotNull(pack);

        assertEquals("package:q.r", key(new JavaAnalysisScope(pack, null)));
    }

    public void testFilesAreKeyedByTheirPathsWhateverTheirOrder() {
        final VirtualFile first = a.getVirtualFile();
        final VirtualFile second = b.getVirtualFile();

        final String key = key(new AnalysisScope(getProject(), List.of(first, second)));

        assertTrue(key, key.startsWith("files:"));
        assertEquals(key, key(new AnalysisScope(getProject(), List.of(second, first))));
        assertFalse(key.equals(key(new AnalysisScope(getProject(), List.of(first)))));
        assertFalse(key.equals(key(new AnalysisScope(getProject(), List.of(second)))));
    }

    public void testANamedScopeIsKeyedByItsName() {
        final GlobalSearchScope named = new DelegatingGlobalSearchScope(GlobalSearchScope.projectScope(getProject())) {
            @Override
            public @NotNull String getDisplayName() {
                return "My scope";
            }
        };

        assertEquals("custom:My scope", key(new AnalysisScope(named, getProject())));
    }

    public void testChangedFilesAreKeyedByTheReferenceAndTheScopeTheyAreWithin() {
        final AnalysisScope module = new AnalysisScope(getModule());

        assertEquals("changed:main:project", key(new ChangedFilesScope(getProject(), "main", null)));
        assertEquals("changed:main:project",
                key(new ChangedFilesScope(getProject(), "main", new AnalysisScope(getProject()))));
        assertEquals("changed:develop:project", key(new ChangedFilesScope(getProject(), "develop", null)));
        assertEquals("changed:main:module:" + getModule().getName(),
                key(new ChangedFilesScope(getProject(), "main", module)));
    }

    // The run keeps the scope as it was chosen, but a resolved one, with the files listed, is the same scope
    // MTR-192: the reference of a key of changed files, which a snapshot keeps
    public void testTheReferenceOfAKeyOfChangedFiles() {
        assertEquals("main", ScopeKey.referenceOf(key(new ChangedFilesScope(getProject(), "main", null))));
        assertEquals("origin/main", ScopeKey.referenceOf("changed:origin/main:module:app;no-tests"));
        assertEquals("main", ScopeKey.referenceOf("changed:main"));
        assertNull(ScopeKey.referenceOf("project"));
        assertNull(ScopeKey.referenceOf(null));
    }

    public void testAColonInTheReferenceIsNotTheEndOfIt() {
        for (String reference : List.of("main@{2026-12-01 10:00}", "HEAD^{/fix: a\\.b}", ":/fix: it", "a\\:b", "::")) {
            final String key = key(new ChangedFilesScope(getProject(), reference, new AnalysisScope(getModule())));

            assertEquals(key, reference, ScopeKey.referenceOf(key));
            assertEquals(key, "module:" + getModule().getName(), ScopeKey.withinOf(key));
        }
    }

    // Those that snapshots and the history already have, a reference with a colon among them
    public void testTheKeysOfBeforeTheEscapeAreReadAsBefore() {
        assertEquals("project", ScopeKey.withinOf("changed:origin/main~2:project"));
        assertEquals("HEAD^{/a\\.b}", ScopeKey.referenceOf("changed:HEAD^{/a\\.b}:directory:src/a:b"));
        assertEquals("directory:src/a:b", ScopeKey.withinOf("changed:HEAD^{/a\\.b}:directory:src/a:b"));
        assertEquals("main@{2026-12-01 10", ScopeKey.referenceOf("changed:main@{2026-12-01 10:00}:project"));
        assertEquals("00}:project", ScopeKey.withinOf("changed:main@{2026-12-01 10:00}:project"));
    }

    public void testChangedFilesHaveTheSameKeyOnceResolved() {
        new FakeChangedFilesProvider(List.of(a.getVirtualFile())).install(getTestRootDisposable());
        final ChangedFilesScope scope = new ChangedFilesScope(getProject(), "main", null);

        assertEquals(key(scope), key(scope.resolve()));
    }

    private static <T extends AnalysisScope> T withoutTests(T scope) {
        scope.setIncludeTestSource(false);
        return scope;
    }

    // MTR-121: the runs of a scope with and without the test sources measure other files, so they are not one series;
    // the key of the scope with them, the usual one, is still the key it always had
    public void testAScopeWithoutTheTestSourcesHasAnotherKey() {
        final PsiDirectory directory = a.getContainingDirectory();
        final String module = getModule().getName();

        assertEquals("project", key(new AnalysisScope(getProject())));
        assertEquals("project;no-tests", key(withoutTests(new AnalysisScope(getProject()))));
        assertEquals("module:" + module + ";no-tests", key(withoutTests(new AnalysisScope(getModule()))));
        assertEquals("modules:" + module + ";no-tests",
                key(withoutTests(new AnalysisScope(new Module[]{getModule()}))));
        assertEquals(key(new AnalysisScope(directory)) + ";no-tests", key(withoutTests(new AnalysisScope(directory))));
        assertEquals(key(new AnalysisScope(a)) + ";no-tests", key(withoutTests(new AnalysisScope(a))));
        final List<VirtualFile> files = List.of(a.getVirtualFile(), b.getVirtualFile());
        assertEquals(key(new AnalysisScope(getProject(), files)) + ";no-tests",
                key(withoutTests(new AnalysisScope(getProject(), files))));
        myFixture.addClass("package q.r; public class Q { }");
        final PsiPackage pack = JavaPsiFacade.getInstance(getProject()).findPackage("q.r");
        assertEquals("package:q.r;no-tests", key(withoutTests(new JavaAnalysisScope(pack, null))));
    }

    public void testChangedFilesWithinAScopeWithoutTheTestSourcesHaveAnotherKey() {
        new FakeChangedFilesProvider(List.of(a.getVirtualFile())).install(getTestRootDisposable());
        final ChangedFilesScope project = new ChangedFilesScope(getProject(), "main",
                withoutTests(new AnalysisScope(getProject())));
        final ChangedFilesScope module = new ChangedFilesScope(getProject(), "main",
                withoutTests(new AnalysisScope(getModule())));

        assertEquals("changed:main:project;no-tests", key(project));
        assertEquals("changed:main:project;no-tests", key(project.resolve()));
        assertEquals("changed:main:module:" + getModule().getName() + ";no-tests", key(module));
        assertEquals("changed:main:project",
                key(new ChangedFilesScope(getProject(), "main", new AnalysisScope(getProject()))));
    }

    // MTR-121: the tab, the history and the CI command tell a scope without the test sources by its name too
    public void testTheNameOfAScopeWithoutTheTestSourcesSaysSo() {
        final AnalysisScope project = new AnalysisScope(getProject());
        final AnalysisScope projectWithoutTests = withoutTests(new AnalysisScope(getProject()));
        final AnalysisScope moduleWithoutTests = withoutTests(new AnalysisScope(getModule()));

        StauLocale.withOverride(Locale.ENGLISH, () -> {
            assertEquals(project.getDisplayName(), ScopeName.of(project));
            assertEquals(project.getDisplayName() + ", without test sources", ScopeName.of(projectWithoutTests));
            assertEquals("Only files changed since main, without test sources",
                    ScopeName.of(new ChangedFilesScope(getProject(), "main", projectWithoutTests)));
            assertEquals("Only files changed since main, within " + moduleWithoutTests.getDisplayName()
                            + ", without test sources",
                    ScopeName.of(new ChangedFilesScope(getProject(), "main", moduleWithoutTests)));
            assertEquals("Only files changed since main",
                    ScopeName.of(new ChangedFilesScope(getProject(), "main", project)));
            return null;
        });
        StauLocale.withOverride(StauLocale.SPANISH, () -> {
            assertEquals(project.getDisplayName() + ", sin código de test", ScopeName.of(projectWithoutTests));
            assertEquals("Solo ficheros cambiados desde main, sin código de test",
                    ScopeName.of(new ChangedFilesScope(getProject(), "main", projectWithoutTests)));
            return null;
        });
    }
}
