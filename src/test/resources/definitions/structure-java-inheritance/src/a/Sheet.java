package a;

/// A concrete method that a subclass makes abstract again.
public abstract class Sheet extends Base {
    protected Sheet() { super(4); }
    @Override public abstract void move();
    @Override public abstract void paint();
    @Override public int cost() { return 1; }
}
