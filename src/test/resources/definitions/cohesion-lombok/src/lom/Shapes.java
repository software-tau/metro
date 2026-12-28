package lom;

import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.Accessors;

@Data
@Accessors(chain = true)
class Chained {
    private int a;
    private int b;
    public int sum() { return a + b; }
    public int viaGetter() { return getA(); }
}

@Getter
@Setter
@Accessors(fluent = true)
class Fluent {
    private int a;
    private int b;
    public int sum() { return a() + b; }
    int one() { return a; }
}

@Getter
class Prefixed {
    @Accessors(prefix = "m") private int mCount;
    @Getter(lazy = true) private final int big = sum();
    @Getter private static int total;
    public int sum() { return mCount; }
}
