package demo;

import java.util.List;

/** Small Java-only project to try Stau Metro with the Kotlin plugin disabled. */
public class Shapes {

    interface Shape {
        double area();
    }

    record Circle(double r) implements Shape {
        public double area() {
            return Math.PI * r * r;
        }
    }

    record Rect(double w, double h) implements Shape {
        public double area() {
            return w * h;
        }
    }

    static double total(List<Shape> shapes) {
        double sum = 0;
        for (Shape s : shapes) {
            if (s != null && s.area() > 0) {
                sum += s.area();
            }
        }
        return sum;
    }

    static String describe(Object o) {
        return switch (o) {
            case Circle c -> "circle " + c.r();
            case Rect r -> "rect " + r.w() + "x" + r.h();
            default -> "unknown";
        };
    }

    static int fib(int n) {
        return n < 2 ? n : fib(n - 1) + fib(n - 2);
    }
}
