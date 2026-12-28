package shop;

import java.util.ArrayList;
import java.util.List;

public class Cart {
    public static final int MAX = 9;
    static int opened;
    private int size;
    private final List<String> lines = new ArrayList<>();
    protected Money total;
    public Cart() { opened++; }
    public int getSize() { return size; }
    public void setSize(int size) { this.size = size; }
    public boolean isBig() { return size > 3; }
    public Cart add(String line) { lines.add(line); return this; }
    void clear() { lines.clear(); }
}
