package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.idea.base.platforms.KotlinPlatformUtils;
import org.jetbrains.kotlin.platform.js.JsPlatforms;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.Set;

/// Which Kotlin declarations have a row ("Qué tiene fila"), seen through `lines-of-code`.
public class KotlinRowsTest extends MetricTestCase {

    static final String SOURCE = """
            package p
            fun top(a: Int) = a
            fun String.ext() = length
            private fun hidden() {}
            class C(val x: Int) {
                constructor() : this(0)
                val twice: Int get() = x * 2
                var plain = 1
                init { println(x) }
                fun m() { fun local() {}; val r = object : Runnable { override fun run() {} }; listOf(1).forEach { } }
                companion object { fun make() = C() }
                class Nested
                object Single
            }
            interface I { fun i() }
            enum class E { A, B }
            annotation class Ann
            object O { fun o() {} }
            """;

    private PsiFile file;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        file = myFixture.addFileToProject("p/K.kt", SOURCE);
    }

    @Override
    protected void tearDown() throws Exception {
        file = null;
        super.tearDown();
    }

    public void testMethodRows() {
        assertEquals(Set.of("p.KKt.top(Int)", "p.KKt.String.ext()", "p.KKt.hidden()", "p.C.<init>(Int)",
                        "p.C.constructor()", "p.C.twice.get()", "p.C.m()", "p.C.Companion.make()", "p.I.i()", "p.O.o()"),
                calculate(MethodMetrics.LINES_OF_CODE, List.of(file)).keySet());
    }

    public void testClassAndInterfaceRows() {
        assertEquals(Set.of("p.C.Companion", "p.C.Nested", "p.C.Single", "p.C", "p.E", "p.O"),
                calculate(ClassMetrics.LINES_OF_CODE, List.of(file)).keySet());
        assertEquals(Set.of("p.I"), calculate(InterfaceMetrics.LINES_OF_CODE, List.of(file)).keySet());
    }

    public void testScriptsAndOtherPlatformsHaveNoRows() {
        final PsiFile script = myFixture.addFileToProject("build.gradle.kts", "fun f() {}\n");
        final PsiFile js = myFixture.addFileToProject("p/J.kt", "package p\nfun j() {}\n");
        KotlinPlatformUtils.setForcedTargetPlatform((KtFile) js, JsPlatforms.INSTANCE.getDefaultJsPlatform());
        assertEquals(Map.of(), calculate(MethodMetrics.LINES_OF_CODE, List.of(script, js)));
    }

    public void testClassRowsComeNestedFirst() {
        assertEquals(List.of("p.C.Companion", "p.C.Nested", "p.C.Single", "p.C", "p.I", "p.E", "p.Ann", "p.O"),
                KotlinRows.classes((KtFile) file).stream().map(KotlinKeys::ofClass).toList());
    }

    public void testMethodsOfAClassAreItsOwn() {
        final KtFile ktFile = (KtFile) file;
        final var c = KotlinRows.classes(ktFile).get(3);
        assertEquals(List.of("p.C.<init>(Int)", "p.C.constructor()", "p.C.twice.get()", "p.C.m()"),
                KotlinRows.methodsOf(c).stream().map(KotlinKeys.ofMethods(ktFile)::get).toList());
    }

    public void testAHalfWrittenFileDoesNotThrow() {
        final PsiFile broken = myFixture.addFileToProject("p/B.kt",
                "package p\nclass D { fun a() = 1 }\nfun b() { when (x) { } }\nfun broken(");
        final Map<String, Double> values = calculate(MethodMetrics.LINES_OF_CODE, List.of(broken));
        assertTrue(values.toString(), values.keySet().containsAll(Set.of("p.D.a()", "p.BKt.b()")));
        assertEquals(Set.of("p.D"), calculate(ClassMetrics.LINES_OF_CODE, List.of(broken)).keySet());
    }

    public void testANamelessClassHasNoRowAndNeitherDoItsFunctions() {
        final PsiFile nameless = myFixture.addFileToProject("p/N.kt",
                "package p\nclass {\n    fun inside() = 1\n}\nfun ok() = 1\nclass D { companion object { fun c() = 1 } }\n");
        final Set<String> methods = calculate(MethodMetrics.LINES_OF_CODE, List.of(nameless)).keySet();
        assertTrue(methods.toString(), methods.containsAll(Set.of("p.NKt.ok()", "p.D.Companion.c()")));
        for (final String key : methods) {
            assertFalse(key, key.startsWith("p..") || key.equals("p.") || key.contains("inside"));
        }
        final Set<String> classes = calculate(ClassMetrics.LINES_OF_CODE, List.of(nameless)).keySet();
        assertTrue(classes.toString(), classes.containsAll(Set.of("p.D", "p.D.Companion")));
        for (final String key : classes) {
            assertFalse(key, key.startsWith("p..") || key.equals("p."));
        }
    }
}
