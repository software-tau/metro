package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiRecursiveElementWalkingVisitor;
import com.intellij.psi.PsiReference;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.kotlin.idea.references.KtReference;
import org.jetbrains.kotlin.kdoc.psi.api.KDoc;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtConstantExpression;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtElement;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtStringTemplateExpression;
import org.jetbrains.kotlin.psi.KtTypeAlias;
import org.jetbrains.kotlin.psi.KtTypeReference;
import stau.metro.core.DependencySink;
import stau.metro.core.RunContext;
import stau.metro.core.SimpleRunContext;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/// The two savings of the Kotlin run that must change no value: references are asked only of the kinds of node that
/// can have one ([KotlinTargets#canHaveReferences], used by [KotlinDependencyCollector]), and the classes of a file
/// are found once per file and run ([KotlinComputations.FileRows#allClasses]), not once per class count.
public class KotlinReferenceKindsTest extends MetricTestCase {

    // One of each construct of the language that has a reference, and the nodes around them that have none
    private static final String RICH = """
            @file:JvmName("RichKt")
            package p

            import q.JavaBase
            import kotlin.properties.Delegates
            import kotlin.collections.List as KList

            typealias Alias = Target

            annotation class Ann(val value: String = "", val more: IntArray = [])

            open class Base(val x: Int) { open fun go(): Int = x }
            class Target(val v: Int) {
                operator fun plus(o: Target) = Target(v + o.v)
                operator fun invoke() = 1
                operator fun get(i: Int) = i
                operator fun set(i: Int, value: Int) {}
                operator fun component1() = v
                operator fun component2() = v
                operator fun iterator(): Iterator<Int> = listOf(v).iterator()
                companion object { fun make() = Target(1); const val K = 2 }
            }
            object Obj { operator fun invoke() = 1 }
            enum class E(val n: Int) { A(1), B(2) { override fun toString() = "b" } }
            interface I { fun act() }

            /** The [Target] and [Base.go] of the docs: KDoc is not walked. */
            @Ann("text") @Ann(more = [1, 2])
            class Derived(x: Int) : Base(x), I {
                constructor() : this(0)
                constructor(s: String) : this(s.length)
                val lazyValue by lazy { 1 }
                var delegated: Int by Delegates.vetoable(0) { _, _, _ -> true }
                override fun act() {}
                fun user(t: Target, j: JavaBase, a: Alias, block: () -> Unit, m: KList<Int>): Int {
                    val (d1, d2) = t
                    for (i in t) { println(i) }
                    for (k in 1..3 step 2) { if (k in listOf(1, 2)) continue }
                    t + t; t(); t[1]; t[2] = 3; Target.make(); Obj(); block()
                    val s = "text ${t.v} and $d1 \\n"; val c = 'c'; val n = 1.5f; val b = true; val z: String? = null
                    val r = z?.length ?: z!!.length
                    val local = object : I { override fun act() {} }
                    class Local { fun f() = j.name }
                    val ref = ::top; val member = Target::v
                    when (val o: Any = t) { is Target -> o.v; else -> 0 }
                    try { throw IllegalStateException(s) } catch (e: Exception) { e.message } finally { }
                    outer@ for (q in 1..2) { for (w in 1..2) { if (w == q) break@outer } }
                    val lam = { p: Int -> p + this@Derived.v2 }
                    var inc = 0; inc++; inc += 2; --inc
                    println(Target.K + E.A.n + missing() + r + c.code + n + if (b) 1 else 2)
                    return (t as Target).v + (t as? Target)?.v!!
                }
                val v2 = 1
            }
            fun top() {}
            val topVal: Int = 3
            fun <T : Comparable<T>> generic(x: T, y: List<T>): T where T : Any = x
            fun Target.ext(): Int = this.v
            """;

    private static final String JAVA_BASE =
            "package q; public class JavaBase { public String getName() { return \"\"; } }";

    private KtFile rich() {
        myFixture.addFileToProject("q/JavaBase.java", JAVA_BASE);
        return (KtFile) myFixture.addFileToProject("p/Rich.kt", RICH);
    }

    // Every PSI element of the file, KDoc left out as the collector leaves it
    private static List<PsiElement> elementsOf(KtFile file) {
        final List<PsiElement> elements = new ArrayList<>();
        file.accept(new PsiRecursiveElementWalkingVisitor() {
            @Override
            public void visitElement(@NotNull PsiElement element) {
                if (element instanceof KDoc) {
                    return;
                }
                elements.add(element);
                super.visitElement(element);
            }
        });
        return elements;
    }

    private static boolean hasKotlinReference(PsiElement element) {
        for (final PsiReference reference : element.getReferences()) {
            if (reference instanceof KtReference) {
                return true;
            }
        }
        return false;
    }

    public void testOnlyTheKindsThatCanHaveReferencesHaveKotlinReferences() {
        final Set<String> kinds = new TreeSet<>();
        for (final PsiElement element : elementsOf(rich())) {
            if (hasKotlinReference(element)) {
                kinds.add(element.getClass().getSimpleName());
                assertTrue(element.getClass().getSimpleName() + " has a Kotlin reference (" + element.getText()
                        + ") but is not a kind that can have one", KotlinTargets.canHaveReferences(element));
            }
        }
        // the fixture does reach the kinds that are not plain names
        assertTrue(kinds.toString(), kinds.containsAll(Set.of("KtNameReferenceExpression",
                "KtOperationReferenceExpression", "KtCallExpression", "KtForExpression", "KtPropertyDelegate",
                "KtDestructuringDeclarationEntry", "KtArrayAccessExpression", "KtCollectionLiteralExpression",
                "KtConstructorDelegationReferenceExpression")));
    }

    public void testLiteralsTypeReferencesAndTokensAreNotAskedForReferences() {
        int checked = 0;
        for (final PsiElement element : elementsOf(rich())) {
            if (element instanceof KtConstantExpression || element instanceof KtStringTemplateExpression
                    || element instanceof KtTypeReference
                    || !(element instanceof KtElement)) {
                assertFalse(element.getClass().getSimpleName() + ": " + element.getText(),
                        KotlinTargets.canHaveReferences(element));
                checked++;
            }
        }
        assertTrue(checked > 50);
    }

    // The uses the collector adds
    private static final class Uses implements DependencySink {
        private final Set<String> named = new LinkedHashSet<>();
        private final Set<String> uses = new TreeSet<>();

        @Override
        public void addNamedClass(@NotNull PsiClass aClass) {
            named.add(String.valueOf(aClass.getQualifiedName()));
        }

        @Override
        public void addUse(@NotNull PsiClass dependent, @NotNull PsiClass used, @NotNull PsiElement place) {
            uses.add(dependent.getQualifiedName() + " -> " + used.getQualifiedName());
        }
    }

    // What the collector did before it asked only some nodes: every Kotlin element of the code asked for its targets
    private static Uses collectAskingEverything(KtFile file) {
        final Uses sink = new Uses();
        KotlinGraph.nodes(file).values().forEach(sink::addNamedClass);
        for (final KtDeclaration declaration : file.getDeclarations()) {
            if (declaration instanceof KtTypeAlias) {
                continue;
            }
            declaration.accept(new PsiRecursiveElementWalkingVisitor() {
                @Override
                public void visitElement(@NotNull PsiElement element) {
                    if (element instanceof KDoc) {
                        return;
                    }
                    if (element instanceof KtElement) {
                        final List<PsiElement> targets = KotlinTargets.of(element);
                        final PsiClass dependent = targets.isEmpty() ? null : KotlinGraph.nodeOf(element);
                        if (dependent != null) {
                            for (final PsiElement target : targets) {
                                for (final PsiClass used : KotlinGraph.classesOf(target)) {
                                    sink.addUse(dependent, used, element);
                                }
                            }
                        }
                    }
                    super.visitElement(element);
                }
            });
        }
        return sink;
    }

    public void testTheCollectorFindsTheSameUsesAsAskingEveryElement() {
        final KtFile file = rich();
        final Uses expected = collectAskingEverything(file);
        final Uses actual = new Uses();
        KotlinDependencyCollector.collect(file, actual);
        assertTrue(expected.uses.toString(), expected.uses.contains("p.Derived -> p.Target"));
        assertTrue(expected.uses.toString(), expected.uses.contains("p.Derived -> p.Base"));
        assertEquals(expected.uses, actual.uses);
        assertEquals(expected.named, actual.named);
    }

    private KtFile classesFile() {
        return (KtFile) myFixture.addFileToProject("p/Classes.kt", """
                package p
                interface I
                class A {
                    class Nested
                    companion object
                    fun m() {
                        class Local
                        val o = object : I {}
                    }
                }
                enum class E { X, Y { fun f() {} } }
                object O
                """);
    }

    private RunContext context() {
        return new SimpleRunContext(getProject(), scopeOf(List.of()));
    }

    public void testEveryClassOfTheFileInDocumentOrderWithoutEnumEntries() {
        final KtFile file = classesFile();
        final List<String> names = new ArrayList<>();
        for (final KtClassOrObject aClass : KotlinComputations.FileRows.of(file, context()).allClasses()) {
            names.add(aClass.getName() == null ? "<anonymous>" : aClass.getName());
            assertFalse(aClass instanceof KtEnumEntry);
        }
        assertEquals(List.of("I", "A", "Nested", "Companion", "Local", "<anonymous>", "E", "O"), names);
    }

    public void testTheClassesAreFoundOncePerFileAndRun() {
        final KtFile file = classesFile();
        final RunContext context = context();
        final List<KtClassOrObject> first = KotlinComputations.FileRows.of(file, context).allClasses();
        assertSame(first, KotlinComputations.FileRows.of(file, context).allClasses());
    }

    public void testAskingAboutAnotherFileDropsTheClassesOfTheFirst() {
        final KtFile file = classesFile();
        final PsiFile other = myFixture.addFileToProject("p/Other.kt", "package p\nclass Z\n");
        final RunContext context = context();
        final List<KtClassOrObject> first = KotlinComputations.FileRows.of(file, context).allClasses();
        assertEquals(1, KotlinComputations.FileRows.of(other, context).allClasses().size());
        final List<KtClassOrObject> again = KotlinComputations.FileRows.of(file, context).allClasses();
        assertNotSame(first, again);
        assertEquals(first, again);
    }
}
