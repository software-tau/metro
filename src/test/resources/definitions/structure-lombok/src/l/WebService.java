package l;

/// `Service` has `getPort`, `setPort`, `getHost` and `log` from Lombok.
public class WebService extends Service {
    private int open;
    @Override public void setPort(int port) { }
    @Override protected void start() { }
    int open() { return open; }
}
