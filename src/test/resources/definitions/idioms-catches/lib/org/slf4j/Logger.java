package org.slf4j;

public interface Logger {
    void debug(String m, Object... o);
    void info(String m, Object... o);
    void warn(String m, Object... o);
    void error(String m, Object... o);
    boolean isDebugEnabled();
}
