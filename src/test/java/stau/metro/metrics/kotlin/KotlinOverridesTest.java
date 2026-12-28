package stau.metro.metrics.kotlin;

import com.intellij.openapi.components.BaseState;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.PersistentStateComponentWithModificationTracker;
import com.intellij.openapi.components.SimplePersistentStateComponent;
import com.intellij.openapi.util.ModificationTracker;
import com.intellij.openapi.util.io.FileUtil;
import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiFile;
import com.intellij.psi.PsiMethod;
import com.intellij.testFramework.PsiTestUtil;
import com.intellij.util.xmlb.SerializationFilter;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.metrics.psi.SuperMethods;
import stau.metro.testutil.KotlinPlatforms;
import stau.metro.testutil.MetricTestCase;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/// `method.overrides` and `method.implementations` of the Kotlin functions and accessors: the Java computation
/// applied to the method that Java sees for each row ([KotlinGraph#rowMethodOf]).
public class KotlinOverridesTest extends MetricTestCase {

    private static final String BROKEN = "\nclass Broken : Base(, Missing { fun m() { missing(; K(\n";

    // Off the EDT, where the compiler can be asked what a member overrides
    @Override
    protected Map<String, Double> calculate(Metric metric, List<PsiFile> files) {
        return KotlinFixtures.inBackground(() -> super.calculate(metric, files));
    }

    private List<PsiFile> hierarchy(String extraKotlin) {
        final List<PsiFile> files = new ArrayList<>();
        files.add(myFixture.addFileToProject("h/JRoot.java", """
                package h;
                public class JRoot { public void jr() {} protected int jf; private int jp; public static int JS; public static void js() {} }
                """));
        files.add(myFixture.addFileToProject("h/JIface.java",
                "package h;\npublic interface JIface { void act(); default void dflt() {} int CONST = 1; }\n"));
        files.add(myFixture.addFileToProject("h/H.kt", KotlinHierarchyTest.H + extraKotlin));
        files.add(myFixture.addFileToProject("h/JSub.java", """
                package h;
                public class JSub extends Base { public JSub() { super(1, 2, 3); } @Override public void work() {} @Override protected void hook() {} }
                """));
        files.add(myFixture.addFileToProject("h/JShape.java", """
                package h;
                public class JShape implements Shape { public double area() { return 1; } public int getSides() { return 1; }
                    public String getTag() { return ""; } public void setTag(String t) {} }
                """));
        files.add(myFixture.addFileToProject("o/JFar.java", """
                package o;
                public class JFar extends h.Mid { public double area() { return 1; } public int getPending() { return 1; } public void todo() {} }
                """));
        return files;
    }

    private static Map<String, Double> of(Object... keysAndValues) {
        final Map<String, Double> map = new LinkedHashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], ((Number) keysAndValues[i + 1]).doubleValue());
        }
        return map;
    }

    private void assertHierarchyValues(List<PsiFile> files) {
        // exactly these rows have a value: a function of a final class, a final or private one, an abstract one (for
        // overrides) and the rows without a method have none
        assertEquals(of(
                "h.Base.work()", 2, "h.Base.hook()", 2, "h.Base.openComputed.get()", 1, "h.Base.toString()", 1,
                "h.Shape.describe()", 1, "h.Base.name.get()", 0, "h.E.f()", 0, "h.Mid.hook()", 0,
                "h.Mid.openComputed.get()", 0, "h.Mid.work()", 0, "h.Shape.label.get()", 0,
                "h.JIface.dflt", 1, "h.JRoot.jr", 1, "h.JShape.area", 0, "h.JShape.getSides", 0,
                "h.JShape.getTag", 0, "h.JShape.setTag", 0, "h.JSub.hook", 0, "h.JSub.work", 0, "o.JFar.area", 0,
                "o.JFar.getPending", 0, "o.JFar.todo", 0), calculate(MethodMetrics.NUM_OVERRIDES, files));
        assertEquals(of("h.Shape.area()", 4, "h.Mid.todo()", 2, "h.JIface.act", 1),
                calculate(MethodMetrics.NUM_IMPLEMENTATIONS, files));
    }

    public void testTheOverridesAndImplementationsOfAMixedProject() {
        assertHierarchyValues(hierarchy(""));
    }

    public void testTheSameValuesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertHierarchyValues(hierarchy(""));
    }

    private static Map<String, Double> withPrefix(Map<String, Double> values, String prefix) {
        final Map<String, Double> own = new LinkedHashMap<>();
        for (final Map.Entry<String, Double> entry : values.entrySet()) {
            if (entry.getKey().startsWith(prefix)) {
                own.put(entry.getKey().substring(prefix.length()), entry.getValue());
            }
        }
        return own;
    }

    // The values of the table of the twin fixture: the same in Kotlin (tk) and in Java (tj)
    public void testTwinClassesGiveTheSameValuesInKotlinAndInJava() {
        final List<PsiFile> files = KotlinHierarchyTest.twinFiles(myFixture);

        final Map<String, Double> overrides = calculate(MethodMetrics.NUM_OVERRIDES, files);
        assertEquals(overrides.toString(), of("Figure.area()", 1, "Figure.name.get()", 0, "Figure.scale(Int)", 1,
                "Figure.toString()", 0, "Shape.describe()", 1, "Tool.clean()", 0), withPrefix(overrides, "tk."));
        assertEquals(overrides.toString(), of("Figure.area", 1, "Figure.getName", 0, "Figure.scale", 1,
                "Figure.toString", 0, "Shape.describe", 1, "Tool.clean", 0), withPrefix(overrides, "tj."));

        final Map<String, Double> implementations = calculate(MethodMetrics.NUM_IMPLEMENTATIONS, files);
        assertEquals(implementations.toString(), of("Shape.area()", 2, "Tool.use()", 1),
                withPrefix(implementations, "tk."));
        assertEquals(implementations.toString(), of("Shape.area", 2, "Tool.use", 1, "Named.getName", 1),
                withPrefix(implementations, "tj."));
    }

    // A Kotlin class of another platform is no overrider
    public void testAKotlinOverriderOfAnotherPlatformDoesNotCount() {
        final PsiFile java = myFixture.addFileToProject("js/JA.java", "package js; public class JA { public void m() {} }");
        final PsiFile kotlin = myFixture.addFileToProject("js/K.kt", "package js\nclass KA : JA() { override fun m() {} }\n");
        final List<PsiFile> files = List.of(java, kotlin);
        assertEquals(1.0, calculate(MethodMetrics.NUM_OVERRIDES, files).get("js.JA.m"));
        KotlinPlatforms.declareJs(getModule());
        assertEquals(0.0, calculate(MethodMetrics.NUM_OVERRIDES, files).get("js.JA.m"));
    }

    // A class that inherits a function from its superclass and the same from an interface, where its parameter is of
    // the type that the class gives as an argument: Java takes them for two
    public void testAFunctionInheritedFromTwoSupertypesIsOne() {
        final List<PsiFile> files = List.of(myFixture.addFileToProject("p/Two.kt", """
                package p
                interface Sink<T> { fun put(item: T): Int; fun take(item: T) { } }
                open class Base { open fun put(item: Int) = 1; open fun take(item: Int) { } }
                abstract class Both : Base(), Sink<Int>
                """));
        assertEquals(1.0, calculate(MethodMetrics.NUM_IMPLEMENTATIONS, files).get("p.Sink.put(T)"));
        assertEquals(1.0, calculate(MethodMetrics.NUM_OVERRIDES, files).get("p.Sink.take(T)"));
        assertEquals(2.0, calculate(ClassMetrics.CLASS_SIZE_OPERATIONS, files).get("p.Both"));
    }

    // Each class that has the function counts once: that of a delegation to an interface of Java, which Java sees too,
    // and the one that Java does not see, over that of a superclass that would do for the interface
    public void testAFunctionDelegatedOrHiddenFromJavaCountsOnce() {
        final PsiFile java = myFixture.addFileToProject("p/Task.java",
                "package p;\npublic interface Task { void run(int times); }\n");
        final PsiFile kotlin = myFixture.addFileToProject("p/Row.kt", """
                package p
                class Written : Task { override fun run(times: Int) { } }
                class Delegated(task: Task) : Task by task
                interface Row { fun align(at: Int): Row }
                open class RowBase { open fun align(at: Int): RowBase = this }
                class RowImpl : RowBase(), Row {
                    @Deprecated("Old", level = DeprecationLevel.HIDDEN)
                    override fun align(at: Int): RowImpl = this
                }
                """);
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final Map<String, Double> values = calculate(MethodMetrics.NUM_IMPLEMENTATIONS, List.of(java, kotlin));
        assertEquals(2.0, values.get("p.Task.run"));
        assertEquals(1.0, values.get("p.Row.align(Int)"));
    }

    // `getState()` of the library is a function, although the class has a private property `state`; the other four are
    // `getStateModificationCount`, `loadState` and those of `PersistentStateComponent`
    public void testAFunctionOfALibraryWithTheNameOfAPrivatePropertyIsInherited() throws IOException {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final Path classes = Files.createTempDirectory(Path.of(FileUtil.getTempDirectory()), "state-classes");
        for (final Class<?> each : List.of(SimplePersistentStateComponent.class, BaseState.class,
                PersistentStateComponentWithModificationTracker.class, PersistentStateComponent.class,
                ModificationTracker.class, SerializationFilter.class)) {
            final String name = each.getName().replace('.', '/') + ".class";
            final Path copy = classes.resolve(name);
            Files.createDirectories(copy.getParent());
            try (InputStream bytes = each.getClassLoader().getResourceAsStream(name)) {
                Files.copy(bytes, copy);
            }
        }
        PsiTestUtil.addLibrary(getTestRootDisposable(), getModule(), "state", classes.getParent().toString(),
                classes.getFileName().toString());
        final List<PsiFile> files = List.of(myFixture.addFileToProject("p/Settings.kt", """
                package p
                import com.intellij.openapi.components.*
                abstract class Settings(state: BaseState) : SimplePersistentStateComponent<BaseState>(state)
                """));
        assertEquals(5.0, calculate(ClassMetrics.NUM_OPERATIONS_INHERITED, files).get("p.Settings"));
    }

    // The compiler adds a `size()` for Java to the `AbstractSet` of Kotlin, besides the getter of its property `size`
    public void testAMethodThatALibraryHasForJavaIsNotInherited() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final KtFile file = (KtFile) myFixture.addFileToProject("p/Names.kt", """
                package p
                abstract class Names : AbstractSet<String>()
                """);
        assertEquals(List.of("getSize"), KotlinFixtures.inBackground(() -> KotlinGraph.nodes(file).values().stream()
                .flatMap(node -> ClassMembers.memberMethods(node).stream()).map(PsiMethod::getName)
                .filter(name -> name.toLowerCase(Locale.ROOT).contains("size")).toList()));
    }

    // The members of the types of Java that Kotlin has with another name or another type
    public void testTheMethodsOfTheJdkAndOfTheStandardLibraryThatAFunctionOverrides() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final KtFile file = (KtFile) myFixture.addFileToProject("p/Mapped.kt", """
                package p
                abstract class Digits : MutableList<Int> {
                    override fun removeAt(index: Int) = 1
                    override fun add(index: Int, element: Int) { }
                }
                abstract class Names : java.util.AbstractList<String>() { override val size get() = 0 }
                abstract class Amount : Number() { override fun toInt() = 1 }
                abstract class Text : CharSequence { override fun get(index: Int) = 'c' }
                class Job : suspend (Int) -> Unit { override suspend fun invoke(p1: Int) { } }
                """);
        assertEquals(new TreeMap<>(Map.of("Digits.removeAt", Set.of("List.remove(int)"),
                "Digits.add", Set.of("List.add(int, E)"),
                "Names.getSize", Set.of("AbstractCollection.size()", "List.size()"),
                "Amount.toInt", Set.of("Number.intValue()"),
                "Text.get", Set.of("CharSequence.charAt(int)"),
                "Job.invoke", Set.of("Function2.invoke(P1, P2)"))), KotlinFixtures.inBackground(() -> {
                    final Map<String, Set<String>> overridden = new TreeMap<>();
                    for (final PsiClass each : KotlinGraph.nodes(file).values()) {
                        SuperMethods.unseenOverrides(each).forEach(override -> overridden.put(
                                each.getName() + "." + override.method().getName(),
                                override.overridden().stream().map(KotlinOverridesTest::signature)
                                        .collect(Collectors.toSet())));
                    }
                    return overridden;
                }));
    }

    private static String signature(PsiMethod method) {
        return method.getContainingClass().getName() + "." + method.getName()
                + Stream.of(method.getParameterList().getParameters())
                .map(parameter -> parameter.getType().getPresentableText()).collect(Collectors.joining(", ", "(", ")"));
    }

    // A file half written: no measure throws and the other rows of the file keep their value
    public void testAFileHalfWrittenThrowsNothing() {
        final List<PsiFile> files = hierarchy(BROKEN);
        for (final Metric metric : List.of(MethodMetrics.NUM_OVERRIDES, MethodMetrics.NUM_IMPLEMENTATIONS)) {
            calculate(metric, files);
        }
        final Map<String, Double> overrides = calculate(MethodMetrics.NUM_OVERRIDES, files);
        assertEquals(overrides.toString(), 2.0, overrides.get("h.Base.hook()"));
        assertEquals(overrides.toString(), 2.0, overrides.get("h.Base.work()"));
    }
}
