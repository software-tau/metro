package p;

interface Shape {
    double area();

    default boolean big() { return area() > 9 || area() < -9; }
}

record Square(double side) implements Shape {
    public double area() { return side * side; }
}
