package demo;

public class Counter {
    private int value;

    public int next() {
        try {
            return ++value;
        } catch (RuntimeException e) {
            throw new IllegalStateException(e);
        }
    }

    public void reset() {
        value = 0;
    }
}
