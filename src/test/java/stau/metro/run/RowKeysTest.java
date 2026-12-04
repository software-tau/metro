package stau.metro.run;

import junit.framework.TestCase;

import java.util.List;
import java.util.Map;

public class RowKeysTest extends TestCase {

    private static RowOrigin origin(String module, String root, String path) {
        return new RowOrigin("file:///" + module + "/" + root + "/" + path, module, root, path);
    }

    public void testAQualifiedKeyIsTakenApart() {
        final String key = RowKeys.qualified("com.acme.Util.m(int[])", "app.main");
        assertEquals("com.acme.Util.m(int[]) [app.main]", key);
        assertEquals("com.acme.Util.m(int[])", RowKeys.plain(key));
        assertEquals(" [app.main]", RowKeys.qualifierOf(key));
        assertEquals("com.acme.Util.m(int[])".length(), RowKeys.qualifierStart(key));
    }

    public void testAPlainKeyHasNoQualifier() {
        for (String key : List.of("com.acme.Util", "p.A.m(int[], String[])", "p.KKt.f(Array<Int>)#2", "")) {
            assertEquals(key, RowKeys.plain(key));
            assertEquals("", RowKeys.qualifierOf(key));
            assertEquals(key.length(), RowKeys.qualifierStart(key));
        }
    }

    public void testTheModuleIsEnoughWhenNoOtherHasIt() {
        final RowOrigin a = origin("a", "src", "com/acme/Util.java");
        final RowOrigin b = origin("b", "src", "com/acme/Util.java");

        assertEquals(Map.of(a, "a", b, "b"), RowKeys.qualifiers(List.of(a, b)));
    }

    public void testTheSourceRootTellsApartTwoOriginsOfAModule() {
        final RowOrigin main = origin("app", "src/main/java", "com/acme/Util.java");
        final RowOrigin test = origin("app", "src/test/java", "com/acme/Util.java");
        final RowOrigin lib = origin("lib", "src/main/java", "com/acme/Util.java");

        assertEquals(Map.of(main, "app, src/main/java", test, "app, src/test/java", lib, "lib"),
                RowKeys.qualifiers(List.of(main, test, lib)));
    }

    public void testTheFileTellsApartTwoOriginsOfASourceRoot() {
        final RowOrigin util = origin("app", "src", "com/acme/Util.java");
        final RowOrigin other = origin("app", "src", "com/acme/Other.java");

        assertEquals(Map.of(util, "app, src, com/acme/Util.java", other, "app, src, com/acme/Other.java"),
                RowKeys.qualifiers(List.of(util, other)));
    }

    public void testAFileOutsideEveryModuleIsNamedByItsPath() {
        final RowOrigin inModule = origin("app", "src", "com/acme/Util.java");
        final RowOrigin outside = new RowOrigin("file:///tmp/Util.java", null, null, "/tmp/Util.java");

        assertEquals(Map.of(inModule, "app", outside, "/tmp/Util.java"),
                RowKeys.qualifiers(List.of(inModule, outside)));
    }

    public void testQualifiersThatWouldBeEqualNameTheWholeOrigin() {
        // a module named like another module and its source root
        final RowOrigin odd = origin("app, src", "x", "A.java");
        final RowOrigin main = origin("app", "src", "A.java");
        final RowOrigin test = origin("app", "test", "A.java");

        assertEquals(Map.of(odd, "app, src, x, A.java", main, "app, src, A.java", test, "app, test, A.java"),
                RowKeys.qualifiers(List.of(odd, main, test)));
    }
}
