package a;

public class A1 {
    b.B1 b;

    static class In {
        c.C1 c;
    }
}

class A2 {
    A1 a;
}

abstract class A3 {
    A2 a;
}

class Alone {
    String s;
}
