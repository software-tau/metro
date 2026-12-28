package m;

public interface Source<T> {
    T convert(T item);
    String getTitle();
    default void start() { }
    static void all() { }
}
