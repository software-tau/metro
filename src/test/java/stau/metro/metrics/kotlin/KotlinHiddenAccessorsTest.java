package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiFile;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.core.Metric;
import stau.metro.metrics.classes.ClassMetrics;
import stau.metro.metrics.interfaces.InterfaceMetrics;
import stau.metro.metrics.methods.MethodMetrics;
import stau.metro.testutil.MetricTestCase;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/// The accessors that Java does not see ([KotlinHiddenAccessors]): the light classes leave out those of a property
/// whose type is a value class, those of a member of a value class and the `@JvmSynthetic` ones. The operations and the
/// overrides count them as those that Java sees. What overrides what comes from the Analysis API, which refuses the
/// EDT: the values are computed in a thread of the pool ([KotlinFixtures#inBackground]).
public class KotlinHiddenAccessorsTest extends MetricTestCase {

    // T is the type of every property: Java sees the accessors when it is Int, and none of them when it is Duration
    private static final String TWIN = """
            interface Clock {
                val period: T
                var limit: T
                val half: T get() = period
            }
            abstract class Base : Clock {
                abstract val a: T
                open val b: T get() = zero()
                open var c: T
                    get() = zero()
                    set(value) { }
                val d: T get() = zero()
                private val e: T get() = zero()
                open var f: T = zero()
                var g: T = zero()
                    private set(value) { field = value }
                var h: T = zero()
                    set(value) { field = value }
                protected open val i: T get() = zero()
                open fun plain() { }
            }
            open class Mid : Base() {
                override val period: T = zero()
                override var limit: T = zero()
                override val a: T get() = zero()
                override val b: T get() = zero()
                override var c: T = zero()
                final override val i: T get() = zero()
            }
            class Leaf(override val b: T) : Mid() {
                override var f: T
                    get() = zero()
                    set(value) { }
                override val half: T get() = zero()
            }
            open class Wider : Clock {
                override var period: T
                    get() = zero()
                    set(value) { }
                override var limit: T = zero()
            }
            class Own(x: T) {
                constructor() : this(zero())
                val y: T get() = zero()
                companion object { val z: T get() = zero() }
            }
            enum class Kind(val w: T) { ONE(zero()); val v: T get() = zero() }
            object Single : Base() {
                override val period: T get() = zero()
                override var limit: T = zero()
                override val a: T = zero()
            }
            fun zero(): T = TODO()
            val top: T get() = zero()
            val T.ext: T get() = this
            """;

    private List<PsiFile> twins() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        return List.of(twin("seen", "Int"), twin("hidden", "kotlin.time.Duration"));
    }

    private PsiFile twin(String name, String type) {
        return myFixture.addFileToProject(name + "/K.kt",
                "package " + name + "\n" + TWIN.replaceAll("\\bT\\b", type));
    }

    private Map<String, Double> values(Metric metric, List<PsiFile> files) {
        return new TreeMap<>(KotlinFixtures.inBackground(() -> calculate(metric, files)));
    }

    // The rows of the package, without its name and with T for the type of the properties
    private static Map<String, Double> of(String name, Map<String, Double> values) {
        final Map<String, Double> own = new TreeMap<>();
        values.forEach((key, value) -> {
            if (key.startsWith(name + ".")) {
                own.put(key.substring(name.length() + 1).replaceAll("kotlin\\.time\\.Duration|\\bInt\\b", "T"), value);
            }
        });
        return own;
    }

    private static Map<String, Double> map(Object... keysAndValues) {
        final Map<String, Double> map = new TreeMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put((String) keysAndValues[i], ((Number) keysAndValues[i + 1]).doubleValue());
        }
        return map;
    }

    private void assertTwins(List<PsiFile> files, Metric metric, Object... expected) {
        final Map<String, Double> values = values(metric, files);
        assertEquals(metric.getId(), map(expected), of("seen", values));
        assertEquals(metric.getId(), map(expected), of("hidden", values));
    }

    // Those with a body and those of an abstract property, in order
    public void testJavaDoesNotSeeTheseAccessors() {
        final List<PsiFile> files = twins();
        assertEquals(List.of(), hiddenOf(files.getFirst(), "Base"));
        assertEquals(List.of("a.get", "b.get", "c.get", "c.set", "d.get", "e.get", "g.set", "h.set", "i.get"),
                hiddenOf(files.getLast(), "Base"));
        assertEquals(List.of("period.get", "limit.get", "limit.set", "half.get"), hiddenOf(files.getLast(), "Clock"));
    }

    private static List<String> hiddenOf(PsiFile file, String name) {
        final KtClassOrObject aClass = KotlinRows.classes((KtFile) file).stream()
                .filter(candidate -> name.equals(candidate.getName())).findFirst().orElseThrow();
        return KotlinFixtures.inBackground(() -> KotlinHiddenAccessors.declaredIn(aClass).stream()
                .map(accessor -> accessor.property().getName() + (accessor.isSetter() ? ".set" : ".get")).toList());
    }

    public void testTheOperationsCountThem() {
        final List<PsiFile> files = twins();
        assertTwins(files, ClassMetrics.CLASS_SIZE_OPERATIONS,
                "Base", 14, "KKt", 3, "Kind", 2, "Leaf", 9, "Mid", 7, "Own", 3, "Own.Companion", 1, "Single", 9,
                "Wider", 3);
        assertTwins(files, ClassMetrics.NUM_OPERATIONS_ADDED,
                "Base", 9, "KKt", 3, "Kind", 1, "Leaf", 0, "Mid", 1, "Own", 1, "Own.Companion", 1, "Single", 1,
                "Wider", 2);
        assertTwins(files, ClassMetrics.NUM_OPERATIONS_INHERITED,
                "Base", 1, "Kind", 0, "Leaf", 5, "Mid", 4, "Own", 0, "Own.Companion", 0, "Single", 8, "Wider", 1);
        assertTwins(files, ClassMetrics.NUM_OPERATIONS_OVERRIDDEN,
                "Base", 0, "Kind", 0, "Leaf", 3, "Mid", 2, "Own", 0, "Own.Companion", 0, "Single", 0, "Wider", 0);
        assertTwins(files, InterfaceMetrics.INTERFACE_SIZE_OPERATIONS,
                "Clock", 4);
        assertTwins(files, ClassMetrics.CLASS_SIZE_OPERATIONS_ATTRIBUTES,
                "Base", 17, "Kind", 4, "Leaf", 16, "Mid", 13, "Own", 3, "Own.Companion", 1, "Single", 14, "Wider", 4);
    }

    public void testTheOverridesOfThem() {
        final List<PsiFile> files = twins();
        assertTwins(files, MethodMetrics.NUM_OVERRIDES,
                "Base.b.get()", 2, "Base.c.get()", 1, "Base.c.set()", 1, "Base.i.get()", 1, "Base.plain()", 0,
                "Clock.half.get()", 1, "Mid.a.get()", 0, "Mid.b.get()", 1, "Wider.period.get()", 0,
                "Wider.period.set()", 0);
        assertTwins(files, MethodMetrics.NUM_IMPLEMENTATIONS);
    }

    public void testTheAccessorsOfAValueClassAndTheSyntheticOnes() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final List<PsiFile> files = List.of(myFixture.addFileToProject("p/K.kt", """
                package p
                interface Named { val name: String }
                @JvmInline value class Id(val raw: Int) : Named {
                    constructor(text: String) : this(text.length)
                    override val name: String get() = ""
                    val twice: Int get() = raw * 2
                    var none: Int
                        get() = 0
                        set(value) { }
                }
                open class Quiet {
                    @get:JvmSynthetic open val a: Int get() = 1
                    @set:JvmSynthetic var b: Int = 0
                        set(value) { field = value }
                }
                class Heir @JvmSynthetic constructor() : Quiet() { @get:JvmSynthetic override val a: Int get() = 2 }
                """));
        // Id: its two constructors and the accessors of name, twice and none; Heir: its constructor, a and that of b
        assertEquals(map("p.Id", 6, "p.Quiet", 2, "p.Heir", 3), values(ClassMetrics.CLASS_SIZE_OPERATIONS, files));
        assertEquals(map("p.Id", 4, "p.Quiet", 2, "p.Heir", 0), values(ClassMetrics.NUM_OPERATIONS_ADDED, files));
        assertEquals(map("p.Id", 0, "p.Quiet", 0, "p.Heir", 1), values(ClassMetrics.NUM_OPERATIONS_INHERITED, files));
        assertEquals(map("p.Id", 0, "p.Quiet", 0, "p.Heir", 1), values(ClassMetrics.NUM_OPERATIONS_OVERRIDDEN, files));
        assertEquals(map("p.Quiet.a.get()", 1), values(MethodMetrics.NUM_OVERRIDES, files));
    }
}
