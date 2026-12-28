package b;

/// `Named` declares `toString` again, but the class has it from `Object`.
public abstract class Plain implements a.Named {
    a.Shape anonymous() { return () -> 1; }
    @Override public boolean equals(Object other) { return this == other; }
}
