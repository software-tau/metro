package p;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;

class Exprs {
    static final int K = 5;
    static final Integer BOXED = 6;
    static int counter;
    int[] data;
    Exprs next;
    private String name;

    class Inner {
        int v = data[0];
    }

    String getName() {
        return name;
    }

    void setName(String name) {
        this.name = name;
    }

    int constants(int a) {
        final int two = 1 + 1;
        int b = K * two + 3;
        return a + K + (-1) + BOXED;
    }

    void assigns(int i) {
        data[i] = data[i + 1]++;
        this.data = new int[]{1, i};
        int[] c = {i, 2};
        int[][] d = new int[i][3];
        next.next.data = c.clone();
        counter = d.length;
    }

    Object refs(Object o) {
        Supplier<String> s = this::getName;
        Function<Exprs, String> f = Exprs::getName;
        IntFunction<int[]> g = int[]::new;
        Supplier<List<String>> h = ArrayList::new;
        Class<?> k = String.class;
        return (Object) (o instanceof String t && !t.isEmpty() ? t.length() : f.apply((Exprs) o));
    }

    void access(Exprs other, Map.Entry<String, Integer> e) {
        other.setName(getName());
        String s = other.next.name + e.getKey();
        for (String unused : List.of(s)) {
            System.out.println(s);
        }
        Exprs.counter++;
        Inner in = other.new Inner();
        in.v = 2;
        @SuppressWarnings("unused" + K) int zz = 0;
        try {
            s.length();
        } catch (RuntimeException ex) {
        }
    }

    void receiver(Exprs this, int a) {
        super.toString();
        Exprs.this.data = null;
        ((Runnable) () -> {}).run();
    }
}
