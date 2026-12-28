package l;

import lombok.Value;

@Value
public class Point implements Comparable<Point> {
    int x;
    int y;
    static int made;
    @Override public int compareTo(Point other) { return x - other.x; }
}
