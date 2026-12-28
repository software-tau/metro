package p;

import java.io.Closeable;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Callable;

abstract class Rets implements Closeable {
    static final boolean ON = true;
    final int id;

    Rets(int id) {
        this.id = id;
    }

    Rets() {
        this(1);
        if (id > 0) return;
        System.out.println("x");
    }

    abstract int none(int a, String... rest) throws IOException;

    void forever() {
        while (true) {
            if (id > 3) return;
        }
    }

    void foreverConst() {
        for (; ON; ) {
            id();
        }
    }

    void foreverBreak() {
        do {
            if (id > 3) break;
        } while (true);
    }

    void thrower() throws IOException, IllegalStateException {
        throw new IOException();
    }

    void both(boolean b) {
        if (b) {
            return;
        } else {
            throw new IllegalStateException("no");
        }
    }

    void switchAll(int a) {
        switch (a) {
            case 1:
                return;
            default:
                throw new IllegalStateException("no");
        }
    }

    void tryReturn(Callable<String> c) throws Exception {
        try (Closeable x = this; this) {
            c.call();
            return;
        } catch (final IOException | RuntimeException e) {
            return;
        } finally {
            id();
        }
    }

    int id() {
        Callable<Integer> c = () -> {
            return 1;
        };
        return id;
    }

    int find(List<String> l, String s) {
        for (String t : l) {
            if (t == null) return -1;
            if (null == s || s != null && t.equals(s)) return 0;
        }
        assert s != null : "s";
        assert l.size() > 1;
        return 1;
    }

    private static int recursive(Rets this_, int n) {
        return n < 2 ? n : recursive(this_, n - 1) + recursive(this_, n - 2);
    }
}
