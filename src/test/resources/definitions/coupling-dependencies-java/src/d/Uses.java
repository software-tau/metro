package d;

import java.util.Map;
import java.util.function.Function;
import java.util.function.Supplier;

class Fields {
    Plain plain;
    Made[] made;
    Map<String, ? extends Far> far;
}

class Signature {
    <X extends Plain & Mark> Made make(Far far) throws Fault {
        return null;
    }
}

class Pattern {
    Object read(Object o) {
        if (o instanceof Pair(var first, int second)) {
            return first;
        }
        return (Made) o;
    }
}

class Chain {
    int depth(Maker maker) {
        return maker.make().far().depth;
    }
}

class Inferred {
    void read(Maker maker) {
        var made = maker.make();
        Function<Integer, Object> f = item -> item;
    }
}

class Statics {
    int read() {
        Plain.start();
        return Plain.count + Plain.LIMIT;
    }
}

class Inherited {
    void call(Sub sub) {
        sub.run();
    }
}

@Note(Far.class)
class Annotated {
}

class Literals {
    Object plain = Plain.class;
    Object made = Made[].class;
}

class Cases {
    int read(Color color) {
        return switch (color) {
            case RED -> 1;
            case BLUE -> 2;
        };
    }
}

class References {
    Supplier<Object> made = Made::new;
    Function<Integer, Object> plain = Plain[]::new;
    Function<Integer, Object> numbers = int[]::new;
}

class Unnamed {
    Object mark = new Mark() {
        Far far;
    };

    Object local() {
        class Local extends Plain {
        }
        return new Local();
    }
}

class Arguments {
    Box<Plain>.In in;
}

class Outer {
    class Inner {
        Object outer() {
            return Outer.this;
        }
    }
}

class Extended extends Plain {
    class Inner {
        void call() {
            Extended.super.run();
        }
    }
}

class Building {
    Object build() {
        return Built.builder().part(1).build();
    }
}

class Builders {
    Built.BuiltBuilder builder;
}

/** {@link Far} */
class Documented {
}
