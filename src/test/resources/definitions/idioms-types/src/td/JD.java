package td;

import java.util.List;
import java.util.function.Predicate;
import other.*;

public class JD<E> {
    Predicate<Object> field = o -> o instanceof String;
    static boolean st;
    static { Object o = ""; st = o instanceof Integer; }
    { Object o = ""; st = o instanceof Long || o instanceof Kid; }

    JD(Object o) { if (!(o instanceof JD<?>)) throw new IllegalStateException(); }

    int plain(Object o) { return o instanceof String ? 1 : o instanceof Integer i && i > 2 ? 2 : 3; }
    boolean sealedOnes(Object o) {
        return o instanceof Base || o instanceof Mid || o instanceof Kid k || o instanceof Low
            || o instanceof w.Load.Done || o instanceof w.Shape;
    }
    boolean arrays(Object o) { return o instanceof String[] || o instanceof Kid[]; }
    boolean library(Object o) { return o instanceof List<?> l && l.isEmpty(); }
    boolean records(Object o) {
        return o instanceof Free(String a, Free(Integer b, var c)) || o instanceof Kid(int x) && x > 1;
    }

    int patterns(Object o) {
        return switch (o) {
            case Integer i -> 1;
            case String s when o instanceof CharSequence -> 2;
            case Free(var a, var b) -> 4;
            case Kid k -> 5;
            case Long _, Double _ -> 7;
            case null, default -> 6;
        };
    }
    int constants(String s) { switch (s) { case "a": return 1; default: return 2; } }
    Object cast(Object o) { return (String) o; }

    @Override public boolean equals(Object o) {
        Predicate<Object> p = x -> x instanceof String;
        Object a = new Object() {
            @Override public boolean equals(Object z) { return z instanceof Integer; }
            boolean m(Object q) { return q instanceof Integer; }
        };
        class Loc { boolean t(Object q) { return q instanceof Long; } }
        return o instanceof JD<?> j && p.test(o) && a.equals(j);
    }
    @Override public int hashCode() { return 1; }
    static boolean equals(Object a, Object b) { return a instanceof String && b instanceof String; }

    static class Nested { boolean n(Object o) { return o instanceof String; } }
    enum Ec {
        A { @Override boolean f(Object o) { return o instanceof String; } }, B;
        boolean f(Object o) { return o instanceof Number; }
    }
}

interface JI { boolean a(Object o); default boolean d(Object o) { return o instanceof String; } }
