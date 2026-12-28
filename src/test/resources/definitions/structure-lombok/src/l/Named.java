package l;

public interface Named {
    String getName();
    default int getAge() { return 0; }
    default void setAge(int age) { }
    default void greet() { }
}
