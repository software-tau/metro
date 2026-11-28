package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiJavaFile;
import com.intellij.psi.PsiMethod;
import com.intellij.psi.PsiMethodCallExpression;
import com.intellij.psi.PsiNewExpression;
import com.intellij.psi.util.PsiTreeUtil;
import org.jetbrains.kotlin.psi.KtCallExpression;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtNamedFunction;
import org.jetbrains.kotlin.psi.KtProperty;
import stau.metro.testutil.MetricTestCase;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/// The nodes of a Kotlin file in the dependency graph ([KotlinGraph]): the classes that Java sees.
public class KotlinGraphTest extends MetricTestCase {

    private static final String KOTLIN = """
            package p
            class Target { companion object; class N { fun m() { n() }; fun n() {} } }
            interface I
            annotation class An
            enum class E { A { fun f() { g() } }; fun g() {} }
            fun top() { val o = object { fun h() { top() } } }
            """;

    private KtFile file;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        file = (KtFile) myFixture.addFileToProject("p/K.kt", KOTLIN);
    }

    private static Set<String> names(Map<PsiElement, PsiClass> nodes) {
        return nodes.values().stream().map(PsiClass::getQualifiedName).collect(Collectors.toSet());
    }

    private KtClassOrObject declaration(String name) {
        return PsiTreeUtil.findChildrenOfType(file, KtClassOrObject.class).stream()
                .filter(aClass -> name.equals(aClass.getName())).findFirst().orElseThrow();
    }

    // The call with the text in the file
    private KtCallExpression call(String text) {
        return PsiTreeUtil.findChildrenOfType(file, KtCallExpression.class).stream()
                .filter(call -> call.getText().equals(text)).findFirst().orElseThrow();
    }

    public void testTheNodesAreTheClassesWithARowTheAnnotationClassesAndTheFileClass() {
        final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes(file);
        assertEquals(Set.of("p.Target", "p.Target.Companion", "p.Target.N", "p.I", "p.An", "p.E", "p.KKt"),
                names(nodes));
        assertEquals(7, nodes.size());
        assertEquals("p.KKt", nodes.get(file).getQualifiedName());
        assertEquals("p.Target.N", nodes.get(declaration("N")).getQualifiedName());
        assertNull(nodes.get(declaration("A")));
    }

    public void testAFileWithoutTopLevelFunctionsOrPropertiesHasNoFileClass() {
        final KtFile classes = (KtFile) myFixture.addFileToProject("r/R.kt", "package r\nclass R\ntypealias S = R\n");
        assertEquals(Set.of("r.R"), names(KotlinGraph.nodes(classes)));
        assertNull(KotlinGraph.nodes(classes).get(classes));
    }

    public void testTheNodesAreWhatJavaResolves() {
        final PsiJavaFile java = (PsiJavaFile) myFixture.addFileToProject("q/J.java",
                "package q; class J { void m() { new p.Target(); p.KKt.top(); } }");
        final PsiNewExpression creation = PsiTreeUtil.findChildOfType(java, PsiNewExpression.class);
        final PsiMethodCallExpression call = PsiTreeUtil.findChildOfType(java, PsiMethodCallExpression.class);
        final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes(file);

        assertEquals(nodes.get(declaration("Target")), creation.getClassReference().resolve());
        assertEquals(nodes.get(file), call.resolveMethod().getContainingClass());
    }

    public void testTheNodeOfAnElementIsThatOfItsNearestClassWithANode() {
        final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes(file);
        assertEquals(nodes.get(declaration("N")), KotlinGraph.nodeOf(call("n()")));
        // an object expression is part of the function that holds it
        assertEquals(nodes.get(file), KotlinGraph.nodeOf(call("top()")));
        // the body of an enum entry is part of the enum
        assertEquals(nodes.get(declaration("E")), KotlinGraph.nodeOf(call("g()")));
    }

    public void testTheSameNameInTwoFilesGivesEachFileItsOwnNode() {
        final KtFile a = (KtFile) myFixture.addFileToProject("p/A.kt", "package p\nclass Dup\n");
        final KtFile b = (KtFile) myFixture.addFileToProject("x/B.kt", "package p\nclass Dup\n");

        for (final KtFile dup : new KtFile[]{a, b}) {
            final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes(dup);
            assertEquals(1, nodes.size());
            final PsiClass node = nodes.values().iterator().next();
            assertEquals("p.Dup", node.getQualifiedName());
            assertSame(dup.getDeclarations().getFirst(), node.getNavigationElement());
        }
    }

    public void testTheFilesOfAMultifileClassShareTheirFileClass() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final String header = "@file:JvmName(\"M\")\n@file:JvmMultifileClass\npackage m\n";
        final KtFile m1 = (KtFile) myFixture.addFileToProject("m/M1.kt", header + "fun one() {}\n");
        final KtFile m2 = (KtFile) myFixture.addFileToProject("m/M2.kt", header + "fun two() {}\n");

        final PsiClass first = KotlinGraph.nodes(m1).get(m1);
        final PsiClass second = KotlinGraph.nodes(m2).get(m2);
        assertNotNull(first);
        assertEquals("m.M", first.getQualifiedName());
        assertEquals(first, second);
    }

    private PsiMethod rowMethod(KtFile kotlin, String property, boolean setter) {
        final KtProperty found = PsiTreeUtil.findChildrenOfType(kotlin, KtProperty.class).stream()
                .filter(p -> property.equals(p.getName())).findFirst().orElseThrow();
        return KotlinGraph.rowMethodOf(setter ? found.getSetter() : found.getGetter());
    }

    public void testTheMethodOfARowIsThatOfItsFunctionOrAccessor() {
        final KtFile h = (KtFile) myFixture.addFileToProject("h/H.kt", KotlinHierarchyTest.H);
        assertEquals("getCustom", rowMethod(h, "custom", false).getName());
        assertEquals("setCustom", rowMethod(h, "custom", true).getName());
        assertEquals("getExtProp", rowMethod(h, "extProp", false).getName());
        final KtNamedFunction twice = PsiTreeUtil.findChildrenOfType(h, KtNamedFunction.class).stream()
                .filter(f -> "twice".equals(f.getName())).findFirst().orElseThrow();
        assertNull(KotlinGraph.rowMethodOf(twice));
        assertNull(KotlinGraph.methodOf(PsiTreeUtil.findChildrenOfType(h, KtProperty.class).stream()
                .filter(p -> "custom".equals(p.getName())).findFirst().orElseThrow().getGetter()));
        final KtNamedFunction work = PsiTreeUtil.findChildrenOfType(h, KtNamedFunction.class).stream()
                .filter(f -> "work".equals(f.getName())).findFirst().orElseThrow();
        assertEquals(KotlinGraph.methodOf(work), KotlinGraph.rowMethodOf(work));
    }
}
