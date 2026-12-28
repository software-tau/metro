package ma;

public class Animal {
    private int id;
    int pkg;
    protected int prot;
    public static int pub;

    public Animal() { }
    protected Animal(int i) { }
    public String name() { return ""; }
    protected void eat() { }
    void pk() { }
    private void secret() { }
    public static void stat() { }
    public final void fin() { }
    public void over(int a) { }
    public void over(String a) { }
}

class Dog extends Animal {
    public int bark;
    int id;
    @Override public String name() { return "d"; }
    @Override public void over(int a) { }
    void own() { }
    public static void stat() { }
}
