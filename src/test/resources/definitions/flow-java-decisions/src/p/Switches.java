package p;

class Switches {
    sealed interface Shape permits Circle, Square, Pair {}
    record Circle(double r) implements Shape {
        Circle {
            if (r < 0) throw new IllegalArgumentException("r" + r);
        }
    }
    record Square(double s) implements Shape {
        Square(double s) {
            this.s = s;
        }

        @Override
        public double s() {
            return s;
        }
    }
    record Pair(Shape a, Shape b) implements Shape {
        Pair(Shape a) {
            this(a, a);
        }
    }
    enum Color {RED, GREEN, BLUE}

    double area(Shape s) {
        return switch (s) {
            case Circle c when c.r() > 10 && c.r() < 20 -> 1;
            case Circle(double r) -> Math.PI * r * r;
            case Square q -> q.s() * q.s();
            case Pair(Circle a, var b) when a.r() == 0 -> area(b);
            case Pair(Shape a, Shape b) -> area(a) + area(b);
        };
    }

    int unconditional(Object o) {
        switch (o) {
            case null:
                return 0;
            case String s when s.isEmpty():
                return 1;
            case Integer i:
                return i;
            case Object x:
                return 2;
        }
    }

    int nullDefault(String s) {
        return switch (s) {
            case "a", "b" -> 1;
            case null, default -> 2;
        };
    }

    int enumExpr(Color c) {
        return switch (c) {
            case RED -> 1;
            case GREEN -> 2;
            case BLUE -> 3;
        };
    }

    int enumStatement(Color c) {
        int r = 0;
        switch (c) {
            case RED:
                r = 1;
            case GREEN:
                r += 2;
                break;
            case BLUE:
        }
        return r;
    }

    int enumArrow(Color c) {
        int r = 0;
        switch (c) {
            case RED -> r = 1;
            case GREEN, BLUE -> {
                r = 2;
                r++;
            }
        }
        return r;
    }

    int yields(int n) {
        return switch (n) {
            case 1:
            case 2:
                yield 3;
            case 3:
                int k = n * 2;
                yield k;
            default:
                yield switch (n % 2) {
                    case 0 -> 1;
                    default -> 2;
                };
        };
    }

    void labelled(int n) {
        sw:
        switch (n) {
            case 1:
                for (int i = 0; i < n; i++) {
                    if (i == 3) break sw;
                    if (i == 2) break;
                }
            case 2:
                break;
        }
    }

    void sealedStatement(Shape s) {
        switch (s) {
            case Circle c -> System.out.println(c);
            case Square q -> {}
            case Pair p -> throw new IllegalStateException();
        }
    }
}
