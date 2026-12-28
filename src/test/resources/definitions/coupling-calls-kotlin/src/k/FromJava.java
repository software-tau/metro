package k;

class FromJava {
    void overloads(Overloads o) {
        o.def(1);
        o.def(1, 2);
        o.def();
    }

    void companion() {
        Overloads.of();
        Overloads.Companion.of();
    }

    void names(Point p) {
        ConstructorsKt.other();
        p.copy(1, 2);
        p.getA();
    }
}
