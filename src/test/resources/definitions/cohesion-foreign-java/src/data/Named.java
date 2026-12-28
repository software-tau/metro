package data;

public interface Named {
    int SIZE = 3;
    String getTitle();
    default int width() { return SIZE; }
    static int calc() { return 1; }
}
