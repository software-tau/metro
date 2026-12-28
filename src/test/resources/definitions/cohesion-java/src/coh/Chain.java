package coh;

public class Chain {
    private int a;
    private static int s;
    static final int K = 7;
    private final int[] arr = new int[K];

    public int one() { return two() + 1; }
    private int two() { return three(); }
    private int three() { return a; }
    public int four() { return Chain.s; }
    public static void five() { s = K; }
    public int six() { Runnable r = () -> a++; r.run(); return 0; }
    public int seven() { return new Object() { int v() { return arr.length; } }.v(); }
    public int eight() { class L { int q = K; } return new L().q; }
    public int even(int n) { return n == 0 ? a : odd(n - 1); }
    public int odd(int n) { return n == 0 ? s : even(n - 1); }
}
