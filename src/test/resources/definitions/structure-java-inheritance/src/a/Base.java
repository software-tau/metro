package a;

public abstract class Base implements Shape {
    static int made;
    protected int id;
    private String name;
    protected Base(int id) { this.id = id; }
    void local() { }
    public void move() { }
    private void secret() { }
    static void reset() { }
    public abstract void draw();
    public abstract int cost();
    @Override public String toString() { return name; }
}
