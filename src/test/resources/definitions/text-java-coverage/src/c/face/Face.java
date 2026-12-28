package c.face;

/** Doc. */
interface Face {
    /** Both. */
    int A = 1, B = 2;
    int C = 3;

    /** Doc. */ void m();
    default void n() { }
    private void o() { }
}
