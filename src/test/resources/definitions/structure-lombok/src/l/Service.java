package l;

import lombok.Getter;
import lombok.Setter;
import lombok.extern.java.Log;

@Log
public class Service {
    @Getter @Setter private int port;
    @Getter protected String host;
    protected void start() { }
    void stop() { }
}
