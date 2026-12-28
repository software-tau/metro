package p;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

class Exprs {
    static int counter;

    boolean conditions(boolean a, boolean b, boolean c, boolean d) {
        boolean x = a || b && c || d;
        boolean y = a && b && c || d;
        boolean z = a && (b && c);
        boolean w = !(a || b) || c;
        return x & y | z ^ w;
    }

    void ternaries(boolean a, boolean b, Object... os) {
        if (a ? b : os == null) {
            counter = a ? 1 : b ? 2 : 3;
        }
        while (a ? b : counter > 2) counter--;
        ternaries(a ? b : a, b ? a : b);
        java.util.Collections.sort(new ArrayList<String>());
        Map<String, List<Integer>> m = new HashMap<>();
        m.computeIfAbsent("a" + 1, k -> new ArrayList<>()).add(counter);
    }

    private static int recursive(Exprs this_, int n) {
        return n < 2 ? n : recursive(this_, n - 1) + recursive(this_, n - 2);
    }
}
