package stau.metro.metrics.kotlin;

import org.jetbrains.kotlin.psi.KtFile;
import stau.metro.testutil.MetricTestCase;

import java.util.List;

/// The keys of the method rows of a Kotlin file, written from the code as the design says ("Clave de la fila").
public class KotlinKeysTest extends MetricTestCase {

    private List<String> keys(String path, String text) {
        final KtFile file = (KtFile) myFixture.addFileToProject(path, text);
        return List.copyOf(KotlinKeys.ofMethods(file).values());
    }

    private List<String> keysOf(String declarations) {
        return keys("p/K.kt", "package p\n" + declarations + "\n");
    }

    public void testTopLevelFunction() {
        assertEquals(List.of("p.KKt.top(Int)"), keysOf("fun top(x: Int) = x"));
    }

    public void testExtensionFunction() {
        assertEquals(List.of("p.KKt.String.ext(Int)"), keysOf("fun String.ext(n: Int) = n"));
    }

    public void testGenericExtensionFunction() {
        assertEquals(List.of("p.KKt.List<T>.second()"), keysOf("fun <T> List<T>.second(): T = this[1]"));
    }

    public void testParameterTypesAreWrittenWithTheWhitespaceRule() {
        assertEquals(List.of("p.KKt.m(Map<String, Int>, (Int) -> Unit, vararg String?)"),
                keysOf("fun m(a: Map< String ,Int >, f: (Int)->Unit, vararg xs: String?) {}"));
    }

    public void testProjectionsAndStars() {
        assertEquals(List.of("p.KKt.v(List<out Number>, Array<*>)"),
                keysOf("fun v(l: List<out Number>, a: Array<*>) {}"));
    }

    public void testSuspendDoesNotChangeTheKey() {
        assertEquals(List.of("p.KKt.susp(Int)"), keysOf("suspend fun susp(x: Int) {}"));
    }

    public void testJvmNameDoesNotChangeTheKey() {
        assertEquals(List.of("p.KKt.named(Int)"), keysOf("@JvmName(\"renamed\") fun named(x: Int) {}"));
    }

    public void testJvmOverloadsGivesOneRow() {
        assertEquals(List.of("p.KKt.over(Int, Int)"), keysOf("@JvmOverloads fun over(a: Int, b: Int = 2) {}"));
    }

    public void testBackticksAreDropped() {
        assertEquals(List.of("p.KKt.with space()"), keysOf("fun `with space`() {}"));
    }

    public void testFileClassReplacesCharactersThatAreNotValidInAnIdentifier() {
        assertEquals(List.of("p.My_utilsKt.f()"), keys("p/my-utils.kt", "package p\nfun f() {}\n"));
    }

    // the compiler puts `_` before a first character that cannot begin an identifier, and changes `$` too
    public void testFileClassHasTheNameThatTheCompilerGivesIt() {
        for (final String name : List.of("2fa.kt", "my-utils.kt", "a$b.kt", "_a.kt", "ñu.kt")) {
            final KtFile file = (KtFile) myFixture.addFileToProject("p/" + name, "package p\nfun f() {}\n");
            assertEquals(List.of(file.getClasses()[0].getQualifiedName() + ".f()"),
                    List.copyOf(KotlinKeys.ofMethods(file).values()));
        }
        assertEquals(List.of("q._2faKt.f()"), keys("q/2fa.kt", "package q\nfun f() {}\n"));
    }

    public void testNoPackageNoLeadingDot() {
        assertEquals(List.of("KKt.f()"), keys("K.kt", "fun f() {}\n"));
    }

    public void testSecondaryConstructor() {
        assertEquals(List.of("p.C.constructor(String)"), keysOf("class C { constructor(s: String) }"));
    }

    public void testAccessorsWithABody() {
        assertEquals(List.of("p.C.w.get()", "p.C.w.set()"), keysOf("class C { var w: Int get() = 1; set(v) {} }"));
    }

    public void testExtensionPropertyAccessor() {
        assertEquals(List.of("p.KKt.String.len.get()"), keysOf("val String.len: Int get() = length"));
    }

    public void testJvmStaticGivesOneRowInTheCompanion() {
        assertEquals(List.of("p.C.Companion.stat()"), keysOf("class C { companion object { @JvmStatic fun stat() {} } }"));
    }

    public void testEnumEntryBody() {
        assertEquals(List.of("p.E.A.f()", "p.E.f()"),
                keysOf("enum class E { A { override fun f() = 1 }; abstract fun f(): Int }"));
    }

    public void testAClashGetsANumber() {
        assertEquals(List.of("p.KKt.g(T)", "p.KKt.g(T)#2"),
                keysOf("fun <T : Number> g(t: T) {}\nfun <T : CharSequence> g(t: T) {}"));
    }

    public void testValueClassMember() {
        assertEquals(List.of("p.V.<init>(Int)", "p.V.f()"),
                keysOf("@JvmInline value class V(val x: Int) { fun f() = x }"));
    }

    public void testMultifileClassPrivateFunctionsKeepTheirFileClass() {
        final String text = "@file:JvmName(\"Multi\")\n@file:JvmMultifileClass\npackage p\nprivate fun same() {}\n";
        assertEquals(List.of("p.AKt.same()"), keys("p/A.kt", text));
        assertEquals(List.of("p.BKt.same()"), keys("p/B.kt", text));
    }

    public void testReformattingKeepsTheKeys() {
        final String compact = """
                package p
                fun m(a: Map<String, Int>, f: (Int) -> Unit, vararg xs: String?) {}
                fun String.ext(l: List<out Number>?, a: Array<*>, g: (String, Int) -> List<Int>) {}
                class C { var w: Map<String, Int> get() = mapOf(); set(v) {} }
                """;
        final String spread = """
                package p
                fun m(a: Map<
                        String ,   Int
                    >, f: ( Int ) ->
                    Unit, vararg   xs: String?) {}
                fun String.ext(l: List< out   Number >?, a: Array< * >,
                    g: (String,Int)->List<Int>) {}
                class C {
                    var w: Map<String,Int>
                        get() = mapOf()
                        set(v) {}
                }
                """;
        final List<String> expected = keys("p/K.kt", compact);
        assertEquals(List.of("p.KKt.m(Map<String, Int>, (Int) -> Unit, vararg String?)",
                "p.KKt.String.ext(List<out Number>?, Array<*>, (String, Int) -> List<Int>)",
                "p.C.w.get()", "p.C.w.set()"), expected);
        assertEquals(expected, keys("q/K.kt", spread));
    }

    public void testAHalfWrittenFileKeepsTheCompleteDeclarations() {
        final List<String> keys = keysOf("fun a(x: Int) = x\nfun b(s: String) {}\nfun broken(");
        assertTrue(keys.toString(), keys.containsAll(List.of("p.KKt.a(Int)", "p.KKt.b(String)")));
    }

    private int typeFiles;

    // the text of the parameter type `written`, as the key of `fun f(x: written) {}` gives it
    private String typeKey(String written) {
        final String key = keys("p/T" + (++typeFiles) + ".kt", "package p\nfun f(x: " + written + ") {}\n")
                .get(0).replaceFirst("^p\\.T\\d+Kt\\.", "p.KKt.");
        return key.substring("p.KKt.f(".length(), key.length() - 1);
    }

    private void assertType(String expected, String... writtenForms) {
        for (final String written : writtenForms) {
            assertEquals(written, expected, typeKey(written));
        }
    }

    public void testTypeTextIsComposedFromItsTokens() {
        assertType("Map<String, Int>", "Map< String ,Int >", "Map<String,Int>");
        assertType("List<out Number>", "List<out Number>", "List< out  Number >");
        assertType("Array<*>", "Array<*>", "Array< * >");
        assertType("(Int) -> Unit", "(Int)->Unit", "( Int )  ->\n Unit");
        assertType("((Int) -> Unit)?", "( (Int)->Unit )?", "( ( Int )  ->\n Unit ) ?");
        assertType("(Int) -> (String) -> Unit", "(Int) -> (String)->Unit");
        assertType("Map<String, (Int) -> Unit>", "Map<String ,(Int)->Unit>");
    }

    public void testAModifierOfTheTypeIsFollowedByOneSpace() {
        assertType("suspend (Int) -> Unit", "suspend(Int)->Unit", "suspend  (Int) -> Unit", "suspend (Int)->Unit");
        assertType("@Composable () -> Unit", "@Composable ()->Unit", "@Composable   ()  ->  Unit");
        assertType("@Size(3) String", "@Size(3)String", "@Size(3)   String");
        assertType("@Ann(\"a  b\") Int", "@Ann(\"a  b\") Int", "@Ann(\"a  b\")Int");
        assertType("@A() () -> Unit", "@A() ()->Unit", "@A()()->Unit");
        assertType("@Café () -> Unit", "@Café ()->Unit");
        assertType("@Size(1, 2) Int", "@Size(1,2)Int", "@Size( 1 ,  2 ) Int");
    }

    public void testStringLiteralsOfAnnotationsGoAsWritten() {
        for (final String written : List.of("@Ann(\"->\") Int", "@Ann(\",\") Int", "@Ann(\"&\") Int",
                "@Ann(\"a\\nb\") Int", "@Ann(\"a\\tb\") Int", "@Ann(\"$x,\") Int", "@Ann(\"a ${x},b\") Int",
                "@Ann(\"a  b\") Int")) {
            assertType(written, written);
        }
    }

    public void testAContextReceiverOfTheTypeIsFollowedByOneSpace() {
        assertType("context(Ctx) () -> Unit", "context(Ctx) ()->Unit", "context (Ctx)() -> Unit");
    }

    public void testATrailingCommaInATypeIsDropped() {
        assertType("Map<String, Int>", "Map<String, Int,>", "Map<String, Int , >");
        assertType("(Int, String) -> Unit", "(Int, String,) -> Unit");
    }

    public void testNamedParametersOfAFunctionTypeHaveOneSpaceAfterTheColon() {
        assertType("(x: Int) -> Unit", "(x: Int) -> Unit", "(x:Int)->Unit", "(x : Int) -> Unit");
    }

    public void testOneSpaceOnEachSideOfAnAmpersand() {
        assertType("T & Any", "T&Any", "T  &  Any");
    }

    public void testAReceiverTypeIsComposedFromItsTokens() {
        assertEquals(List.of("p.KKt.Map<String, Int>.ext()"), keysOf("fun Map< String ,Int >.ext() {}"));
    }

    public void testCommentsInATypeDoNotEnterTheKey() {
        assertEquals(List.of("p.KKt.f(Map<String, Int>, suspend (Int) -> Unit)"),
                keysOf("fun f(a: Map</* c */String, // line\n Int>, b: suspend/* c */(Int)->Unit) {}"));
    }

    public void testAnnotationsOfTheTypeEnterTheKeyAndThoseOfTheParameterDoNot() {
        assertEquals(List.of("p.KKt.f(Int, @Ann Int)"), keysOf("fun f(@Ann a: Int, b: @Ann Int) {}"));
    }

    // XML does not allow it, not even escaped, and the snapshots and the baseline are XML
    public void testAControlCharacterOfANameIsReplaced() {
        assertEquals(List.of("p.KKt.a\uFFFDb(`c\uFFFD`)"), keysOf("fun `a\u0001b`(x: `c\u0002`) {}"));
    }
}
