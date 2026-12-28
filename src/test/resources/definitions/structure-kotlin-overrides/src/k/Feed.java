package k;

import java.util.List;
import java.util.Map;

public interface Feed {
    void raw(List items);
    default void map(Map items) { }
    default int count() { return 0; }
}
