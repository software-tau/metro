package ma;

public class Holder {
    private static class Priv { public int x; void m() { } }
    public static class Pub { protected int y; protected void n() { } }
    interface Inner { int CONST = 1; void z(); }
}
