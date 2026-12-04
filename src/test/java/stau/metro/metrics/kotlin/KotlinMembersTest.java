package stau.metro.metrics.kotlin;

import com.intellij.psi.PsiClass;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiMethod;
import org.jetbrains.kotlin.psi.KtClassOrObject;
import org.jetbrains.kotlin.psi.KtDeclaration;
import org.jetbrains.kotlin.psi.KtEnumEntry;
import org.jetbrains.kotlin.psi.KtFile;
import org.jetbrains.kotlin.psi.KtParameter;
import org.jetbrains.kotlin.psi.KtProperty;
import com.intellij.psi.PsiField;
import com.intellij.psi.PsiMember;
import com.intellij.psi.PsiModifier;
import com.intellij.psi.util.PsiTreeUtil;
import stau.metro.metrics.psi.ClassMembers;
import stau.metro.testutil.MetricTestCase;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/// The operations of the Kotlin classes ([KotlinMembers#isWritten]), asked of the methods of the node of each class
/// of the hierarchy fixture, and the parity of the model ("Foco" 9 of the plan).
public class KotlinMembersTest extends MetricTestCase {

    private KtFile hierarchy() {
        myFixture.addFileToProject("h/JRoot.java", """
                package h;
                public class JRoot { public void jr() {} protected int jf; private int jp; public static int JS; public static void js() {} }
                """);
        myFixture.addFileToProject("h/JIface.java",
                "package h;\npublic interface JIface { void act(); default void dflt() {} int CONST = 1; }\n");
        final KtFile file = (KtFile) myFixture.addFileToProject("h/H.kt", KotlinHierarchyTest.H);
        myFixture.addFileToProject("h/JSub.java", """
                package h;
                public class JSub extends Base { public JSub() { super(1, 2, 3); } @Override public void work() {} @Override protected void hook() {} }
                """);
        myFixture.addFileToProject("h/JShape.java", """
                package h;
                public class JShape implements Shape { public double area() { return 1; } public int getSides() { return 1; }
                    public String getTag() { return ""; } public void setTag(String t) {} }
                """);
        myFixture.addFileToProject("o/JFar.java", """
                package o;
                public class JFar extends h.Mid { public double area() { return 1; } public int getPending() { return 1; } public void todo() {} }
                """);
        return file;
    }

    // a method as `name(number of parameters)`; a constructor is `new`
    private static String describe(PsiMethod method) {
        return (method.isConstructor() ? "new" : method.getName()) + "(" + method.getParameterList().getParametersCount()
                + ")";
    }

    private static Map<String, TreeSet<String>> writtenMethods(KtFile file) {
        final Map<String, TreeSet<String>> written = new TreeMap<>();
        for (final PsiClass node : KotlinGraph.nodes(file).values()) {
            final TreeSet<String> methods = new TreeSet<>();
            for (final PsiMethod method : node.getMethods()) {
                final Boolean answer = KotlinMembers.isWritten(method);
                assertNotNull(node.getQualifiedName() + " " + describe(method), answer);
                if (answer) {
                    methods.add(describe(method));
                }
            }
            written.put(node.getQualifiedName(), methods);
        }
        return written;
    }

    private static TreeSet<String> set(String... methods) {
        return new TreeSet<>(List.of(methods));
    }

    private void assertWrittenMethods() {
        final KtFile file = hierarchy();
        final Map<String, TreeSet<String>> expected = new TreeMap<>();
        expected.put("h.Shape", set("area(0)", "describe(0)", "getSides(0)", "getLabel(0)", "getTag(0)", "setTag(1)"));
        expected.put("h.Named", set("getName(0)"));
        expected.put("h.Base", set("new(3)", "new(0)", "work(0)", "keep(0)", "hook(0)", "hidden(0)",
                "inside$light_idea_test_case(0)", "getComputed(0)", "getCustom(0)", "setCustom(1)",
                "getOpenComputed(0)", "getName(0)", "toString(0)", "ext(1)", "getExtProp(1)"));
        expected.put("h.Base.Companion", set("make(0)", "plain(0)"));
        expected.put("h.Mid", set("getPending(0)", "todo(0)", "work(0)", "hook(0)", "getOpenComputed(0)"));
        expected.put("h.Leaf", set("new(2)", "area(0)", "todo(0)", "describe(0)"));
        expected.put("h.E", set("new(1)", "f(0)"));
        expected.put("h.Single", set("area(0)"));
        expected.put("h.V", set("getName(0)"));
        expected.put("h.Deleg", set("new(1)"));
        expected.put("h.Over", set("new(2)", "o(2)"));
        expected.put("h.KImpl", set("act(0)", "dflt(0)"));
        expected.put("h.KSubOfJava", set("jr(0)"));
        expected.put("h.HKt", set("top(0)", "topPrivate(0)"));
        for (final String name : List.of("h.Sealed", "h.Sealed.One", "h.Sealed.Two", "h.Plain", "h.An")) {
            expected.put(name, set());
        }
        assertEquals(expected, writtenMethods(file));

        // a physical method is not asked
        assertNull(KotlinMembers.isWritten(myFixture.findClass("h.JRoot").findMethodsByName("jr", false)[0]));

        // the methods of each node that count are the method rows that its class declares but `<init>`, its primary
        // constructor if written and the accessors of its abstract properties (one for a val, two for a var); except
        // in the value class, whose constructor and functions Java does not see
        final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes(file);
        for (final KtClassOrObject aClass : KotlinRows.classes(file)) {
            final PsiClass node = nodes.get(aClass);
            assertNotNull(aClass.getName(), node);
            int expectedCount = (int) KotlinRows.declaredMethodsOf(aClass).stream()
                    .filter(method -> !KotlinRows.isInitRow(method)).count()
                    + (aClass.getPrimaryConstructor() != null ? 1 : 0);
            for (final KtDeclaration declaration : aClass.getDeclarations()) {
                if (declaration instanceof KtProperty property && KotlinMembers.isAbstractProperty(property)) {
                    expectedCount += property.isVar() ? 2 : 1;
                }
            }
            final int declared = ClassMembers.declaredMethods(node).length;
            if ("V".equals(aClass.getName())) {
                assertEquals(3, expectedCount);
                assertEquals(1, declared);
            } else {
                assertEquals(node.getQualifiedName(), expectedCount, declared);
            }
        }
    }

    public void testTheOperationsOfTheNodesOfTheHierarchy() {
        assertWrittenMethods();
    }

    public void testTheSameOperationsWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertWrittenMethods();
    }

    private static String nameOf(KtDeclaration attribute) {
        return ((com.intellij.psi.PsiNamedElement) attribute).getName();
    }

    private void assertAttributes() {
        final KtFile file = hierarchy();
        final Map<String, List<String>> expected = new TreeMap<>();
        expected.put("h.Base", List.of("id", "secret", "state", "priv", "custom", "onlySet", "late", "lazyOne",
                "overridable", "guarded"));
        expected.put("h.Base.Companion", List.of("C", "inst"));
        expected.put("h.Mid", List.of("overridable", "guarded", "sides", "tag"));
        expected.put("h.Leaf", List.of("title", "count", "pending"));
        expected.put("h.E", List.of("code", "A", "B"));
        expected.put("h.Single", List.of("sides", "tag", "x", "K"));
        expected.put("h.V", List.of("raw"));
        expected.put("h.Over", List.of("a", "b"));
        final Map<String, List<String>> actual = new TreeMap<>();
        final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes(file);
        for (final KtClassOrObject aClass : KotlinRows.classes(file)) {
            final PsiClass node = nodes.get(aClass);
            assertNotNull(aClass.getName(), node);
            final List<String> names = new ArrayList<>();
            final Set<KtDeclaration> attributes = new HashSet<>();
            for (final KtDeclaration attribute : KotlinMembers.attributes(aClass)) {
                names.add(nameOf(attribute));
                attributes.add(attribute);
            }
            if (!names.isEmpty()) {
                actual.put(node.getQualifiedName(), names);
            }

            // the parity of the model ("Foco" 9): the attributes of the tree are the fields that Java sees, which
            // the node and, for a companion object, the class that contains it give to the class
            final List<PsiField> fields = new ArrayList<>(List.of(node.getFields()));
            if (aClass instanceof org.jetbrains.kotlin.psi.KtObjectDeclaration object && object.isCompanion()) {
                final KtClassOrObject outer = PsiTreeUtil.getParentOfType(aClass, KtClassOrObject.class, true);
                fields.addAll(List.of(nodes.get(outer).getFields()));
            }
            final Set<PsiElement> seen = new HashSet<>();
            for (final PsiField field : fields) {
                final PsiElement declaration = field.getNavigationElement();
                if ((declaration instanceof KtProperty || declaration instanceof KtParameter
                        || declaration instanceof KtEnumEntry)
                        && PsiTreeUtil.getParentOfType(declaration, KtClassOrObject.class, true) == aClass) {
                    seen.add(declaration);
                }
            }
            assertEquals(node.getQualifiedName(), new HashSet<PsiElement>(attributes), seen);
        }
        assertEquals(expected, actual);
    }

    public void testTheAttributesOfTheHierarchy() {
        assertAttributes();
    }

    public void testTheSameAttributesWithTheStandardLibrary() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        assertAttributes();
    }

    // a member as `name visibility`, and a field as `field name visibility of its class`
    private static String describeMember(PsiMember member) {
        final String visibility = member.hasModifierProperty(PsiModifier.PRIVATE) ? "private"
                : member.hasModifierProperty(PsiModifier.PROTECTED) ? "protected"
                : member.hasModifierProperty(PsiModifier.PUBLIC) ? "public" : "package";
        return member instanceof PsiField
                ? "field " + member.getName() + " " + visibility + " of " + member.getContainingClass().getQualifiedName()
                : member.getName() + " " + visibility;
    }

    private static List<String> attributeMembersOf(Map<PsiElement, PsiClass> nodes, KtClassOrObject aClass) {
        final List<PsiMember> members = KotlinMembers.attributeMembers(nodes.get(aClass));
        assertNotNull(aClass.getName(), members);
        final List<String> described = new ArrayList<>();
        for (final PsiMember member : members) {
            described.add(describeMember(member));
        }
        return described;
    }

    // Each attribute as the member that carries its visibility: its getter, else its field
    public void testTheMembersOfTheAttributes() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        final KtFile file = hierarchy();
        final Map<PsiElement, PsiClass> nodes = KotlinGraph.nodes(file);
        final Map<String, KtClassOrObject> classes = new TreeMap<>();
        for (final KtClassOrObject aClass : KotlinRows.classes(file)) {
            classes.put(nodes.get(aClass).getQualifiedName(), aClass);
        }
        assertEquals(List.of("getId public", "getSecret protected", "getState public", "field priv private of h.Base",
                        "getCustom public", "getOnlySet public", "getLate public", "getLazyOne public",
                        "getOverridable public", "getGuarded protected"),
                attributeMembersOf(nodes, classes.get("h.Base")));
        assertEquals(List.of("field C public of h.Base", "getInst public"),
                attributeMembersOf(nodes, classes.get("h.Base.Companion")));
        assertEquals(List.of("getCode public", "field A public of h.E", "field B public of h.E"),
                attributeMembersOf(nodes, classes.get("h.E")));
        // protected without the code saying so: it overrides a protected property
        assertTrue(attributeMembersOf(nodes, classes.get("h.Mid")).contains("getGuarded protected"));

        // not a node of a Kotlin source file
        assertNull(KotlinMembers.attributeMembers(myFixture.findClass("h.JRoot")));
    }

    public void testWhichPropertiesAreStored() {
        final KtFile file = (KtFile) myFixture.addFileToProject("s/S.kt", """
                package s
                abstract class S {
                    var x: Int
                    init { x = 1 }
                    val y: Int get() = 1
                    var z: Int = 0
                        get() = field
                        set(v) { field = v }
                    var w: Int
                        get() = 1
                        set(v) {}
                    abstract val a: Int
                    val String.e: Int get() = 1
                }
                """);
        final Map<String, Boolean> expected = Map.of("x", true, "y", false, "z", true, "w", false, "a", false,
                "e", false);
        final Map<String, Boolean> actual = new TreeMap<>();
        for (final KtDeclaration declaration : file.getDeclarations().get(0) instanceof KtClassOrObject aClass
                ? aClass.getDeclarations() : List.<KtDeclaration>of()) {
            if (declaration instanceof KtProperty property) {
                actual.put(property.getName(), KotlinMembers.isStored(property));
            }
        }
        assertEquals(new TreeMap<>(expected), actual);
    }

    // A property of type Unit: Java sees its getter as returning Unit, not void, so it is not taken for a setter
    public void testAPropertyOfTypeUnit() {
        KotlinFixtures.addStdlib(getModule(), getTestRootDisposable());
        myFixture.addFileToProject("u/U.kt", """
                package u
                class U {
                    val v: Unit = Unit
                    var w: Unit = Unit
                    val g: Unit get() { }
                }
                """);
        final PsiClass aClass = myFixture.findClass("u.U");
        final List<String> attributes = new ArrayList<>();
        for (final PsiMember member : KotlinMembers.attributeMembers(aClass)) {
            attributes.add(member.getName());
        }
        assertEquals(List.of("getV", "getW"), attributes);
        final Map<String, Boolean> written = new TreeMap<>();
        for (final PsiMethod method : aClass.getMethods()) {
            if (!method.isConstructor()) {
                written.put(method.getName(), KotlinMembers.isWritten(method));
            }
        }
        assertEquals(Map.of("getV", false, "getW", false, "setW", false, "getG", true), written);
    }

    // Only an unqualified `field` of an accessor is the backing field: not the selector of another object, nor a
    // local variable or a parameter that happens to be called `field`
    public void testOnlyAnUnqualifiedFieldIsTheBackingField() {
        final KtFile file = (KtFile) myFixture.addFileToProject("f/F.kt", """
                package f
                class Node { val field: Int = 1 }
                class Wrapper(private val node: Node) {
                    val value: Int get() = node.field
                    val local: Int get() { val field = 1; return field }
                    var param: Int
                        get() = 1
                        set(field) { println(field) }
                    var real: Int = 0
                        get() = field
                        set(v) { field = v }
                    val safe: Int? get() = node?.field
                    val nested: Int get() = run { field }
                }
                """);
        final Map<String, Boolean> actual = new TreeMap<>();
        for (final KtDeclaration declaration : file.getDeclarations()) {
            if (declaration instanceof KtClassOrObject aClass && "Wrapper".equals(aClass.getName())) {
                for (final KtDeclaration member : aClass.getDeclarations()) {
                    if (member instanceof KtProperty property) {
                        actual.put(property.getName(), KotlinMembers.isStored(property));
                    }
                }
            }
        }
        assertEquals(new TreeMap<>(Map.of("value", false, "local", false, "param", false, "real", true,
                "safe", false, "nested", true)), actual);
    }
}
