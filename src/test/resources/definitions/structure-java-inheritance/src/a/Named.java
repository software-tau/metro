package a;

/// Takes the body of `label` away and declares again a method that every object has.
public interface Named extends Shape {
    String NAME = "", TITLE = "";
    String label();
    String toString();
    default void rename(String name) { }
}
