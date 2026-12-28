package ma;

public interface Speaker {
    void speak();
    default void loud() { speak(); }
    static void util() { }
    private void pri() { }
}
