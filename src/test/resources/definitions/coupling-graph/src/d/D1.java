package d;

public class D1 {
    D2 next;
}

class D2 {
    D3 next;
}

class D3 {
    D1 next;
    D4 other;
}

class D4 {
    D5 next;
}

class D5 {
    D4 next;
    b.B1 b;
}

class X {
    static class In {
        Y y;
    }
}

class Y {
    X.In in;
}
