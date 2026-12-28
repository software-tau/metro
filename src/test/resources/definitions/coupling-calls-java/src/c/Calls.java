package c;

import java.util.List;

class Calls {
    int f = Svc.of().getCount();

    static {
        Svc.sm();
    }

    {
        Svc.sm();
    }

    void m(List<String> l) {
        new Sized(1);
        l.size();
        l.add("a");
        l.add(0, "b");
        l.size();
        Runnable r = Svc::sm;
        int[] a = new int[2];
        Root root = new Root() {
            public void r() {
                Svc.of();
            }
        };
        Runnable s = () -> new Svc(1).a(1);
    }

    int vs(int... v) {
        return vs(vs(), vs(1, 2));
    }

    static class In {
        void w() {
            new Svc(2).rec(1);
        }
    }
}

class Sized {
    Sized(int a) {
    }

    static int one() {
        return 1;
    }

    static int two() {
        return 2;
    }
}

class Anonymous {
    Object a = new Sized(Sized.one()) {
        int b = Sized.two();

        void z() {
            Svc.sm();
        }
    };
    Object c = new Runnable() {
        public void run() {
        }
    };
    Object d = new NoConstructor() { };
}

@interface Note {
    int n() default 0;

    String value() default "";
}

@Note("x")
class Values {
    @Note(n = 1)
    int f;

    int m(Note a) {
        return a.n();
    }

    Object byName() throws Exception {
        return Values.class.getMethod("byName");
    }
}
