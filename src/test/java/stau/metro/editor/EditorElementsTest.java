package stau.metro.editor;

import com.intellij.lang.injection.InjectedLanguageManager;
import com.intellij.lang.injection.MultiHostInjector;
import com.intellij.lang.injection.MultiHostRegistrar;
import com.intellij.lang.java.JavaLanguage;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.util.TextRange;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiLanguageInjectionHost;
import com.intellij.psi.PsiLiteralExpression;
import com.intellij.psi.search.GlobalSearchScope;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.kotlin.KotlinFixtures;
import stau.metro.testutil.ExcludedPaths;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;

/// Where the editor puts what it says about an element ([EditorElements]): the hint above the first line of the
/// declaration after its doc comment, the problem on its name, or on its first word when it has no name (a Kotlin
/// secondary constructor, an accessor, a companion object without a name).
public class EditorElementsTest extends MetricTestCase {

    private static final List<Metric> METRICS = List.of(MethodMetrics.CYCLOMATIC_COMPLEXITY,
            ClassMetrics.WEIGHTED_METHOD_COMPLEXITY);

    public void testJava() {
        final PsiFile file = myFixture.configureByText("Shop.java", LocalMetricsTest.JAVA);
        assertEquals(List.of(
                "Shop @ public class Shop {",
                "Shop @ public Shop(int stock) { this.stock = stock; }",
                "take @ @Deprecated",
                "Base @ abstract static class Base<T> {",
                "run @ void run(List<T> out) { while (out.size() < 3) { out.add(make()); } }",
                "describe @ String describe() {"), describe(file));
    }

    public void testKotlin() {
        final PsiFile file = myFixture.configureByText("Shop.kt", LocalMetricsTest.KOTLIN);
        assertEquals(List.of(
                "Shop @ class Shop(private var stock: Int) {",
                "constructor @ constructor() : this(0) {",
                "take @ fun take(n: Int, partial: Boolean): Int {",
                "get @ get() {",
                "object @ companion object {",
                "create @ fun create() = Shop(1)"), describe(file));
    }

    public void testMeasuredFiles() {
        assertTrue(EditorElements.measures(myFixture.configureByText("A.java", "class A {}")));
        assertTrue(EditorElements.measures(myFixture.configureByText("A.kt", "class A")));
        assertFalse(EditorElements.measures(myFixture.configureByText("a.txt", "class A {}")));
        assertFalse("a compiled class", EditorElements.measures(
                myFixture.getJavaFacade().findClass("java.lang.String").getContainingFile()));
    }

    // No hints and no problems: a run does not measure it either
    public void testAFileThatTheProjectExcludesFromTheMetricsIsNotMeasured() {
        final PsiFile java = myFixture.addFileToProject("legacy/A.java", "package legacy; class A {}");
        final PsiFile kotlin = myFixture.addFileToProject("legacy/B.kt", "package legacy\nclass B");
        final PsiFile other = myFixture.addFileToProject("other/C.java", "package other; class C {}");
        assertTrue(EditorElements.measures(java));

        ExcludedPaths.set(getProject(), getTestRootDisposable(), java.getVirtualFile().getParent());

        assertFalse(EditorElements.measures(java));
        assertFalse(EditorElements.measures(kotlin));
        assertTrue(EditorElements.measures(other));
    }

    // The decompiled file of a Kotlin library class is a KtFile that is not a PsiCompiledElement: its support must not
    // handle it, or each `/* compiled code */` body gets a hint
    public void testADecompiledKotlinFileIsNotMeasured() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final PsiClass pair = myFixture.getJavaFacade().findClass("kotlin.Pair", GlobalSearchScope.allScope(getProject()));
        assertNotNull(pair);
        final PsiFile decompiled = pair.getNavigationElement().getContainingFile();
        assertTrue("a decompiled Kotlin file: " + decompiled.getClass(),
                decompiled instanceof KtFile ktFile && ktFile.isCompiled());
        assertFalse(EditorElements.measures(decompiled));

        // the file facade of the library: the decompiled file of top-level functions
        final PsiClass facade = myFixture.getJavaFacade()
                .findClass("kotlin.collections.CollectionsKt", GlobalSearchScope.allScope(getProject()));
        assertNotNull(facade);
        assertFalse(EditorElements.measures(facade.getNavigationElement().getContainingFile()));
    }

    // For each element with a value, in the order of the file: "<anchor text> @ <line of the hint offset>"
    private List<String> describe(PsiFile file) {
        return EditorTestSupport.inBackground(() -> {
            final Map<Metric, Map<PsiElement, Double>> values = FileValues.of(file).of(METRICS);
            final String text = file.getText();
            return FileValues.rows(values).stream()
                    .map(element -> {
                        final int offset = EditorElements.hintOffset(element);
                        final int end = text.indexOf('\n', offset);
                        return EditorElements.anchor(element).getText() + " @ "
                                + text.substring(offset, end < 0 ? text.length() : end).trim();
                    })
                    .toList();
        });
    }

    // A class in a string is a text of the class that has it: no run has a row for it
    public void testTheCodeInAStringIsNotMeasured() {
        final Disposable injection = Disposer.newDisposable();
        try {
            InjectedLanguageManager.getInstance(getProject()).registerMultiHostInjector(new MultiHostInjector() {
                @Override
                public void getLanguagesToInject(@NotNull MultiHostRegistrar registrar, @NotNull PsiElement context) {
                    if (context.getText().startsWith("\"class")) {
                        registrar.startInjecting(JavaLanguage.INSTANCE).addPlace(null, null,
                                (PsiLanguageInjectionHost) context,
                                new TextRange(1, context.getTextLength() - 1)).doneInjecting();
                    }
                }

                @Override
                public @NotNull List<? extends Class<? extends PsiElement>> elementsToInjectIn() {
                    return List.of(PsiLiteralExpression.class);
                }
            }, injection);
            final PsiFile file = myFixture.configureByText("Host.java",
                    "class Host { String s = \"class Inside { int a() { return 1; } }\"; }");
            final PsiElement inside = InjectedLanguageManager.getInstance(getProject())
                    .findInjectedElementAt(file, file.getText().indexOf("Inside"));
            assertNotNull("the string is code", inside);
            assertEquals(JavaLanguage.INSTANCE, inside.getContainingFile().getLanguage());

            assertTrue(EditorElements.measures(file));
            assertFalse(EditorElements.measures(inside.getContainingFile()));
        } finally {
            Disposer.dispose(injection);
        }
    }
}
