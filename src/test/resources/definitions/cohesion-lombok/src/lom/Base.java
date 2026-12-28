package lom;

import lombok.Getter;
import lombok.ToString;

@Getter
@ToString
class Base {
    private int a;
    private int b;
    void m() { }
    void n() { }
}

class Sub extends Base {
    @Override public int getA() { return 1; }
    @Override public int getB() { return 2; }
    @Override void m() { }
    @Override public String toString() { return ""; }
}
