package c;

import java.util.function.Supplier;

class Base {
    Base() {
    }

    Base(int a) {
    }

    Base(String s, int... rest) {
        this(1);
    }
}

class NoConstructor extends Base {
}

class EmptyConstructor extends Base {
    EmptyConstructor() {
    }
}

class Explicit extends Base {
    Explicit() {
        super();
    }

    Explicit(int a) {
        super(a);
    }
}

class Creator {
    Object a = new Base();
    Object b = new Base(2) { };
    Supplier<Object> c = Base::new;

    void m() {
        new Base("x", 1, 2);
    }
}

enum Level {
    A, B(2), C(3) { };

    Level() {
    }

    Level(int a) {
    }
}
