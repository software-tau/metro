package p;

import java.util.function.Supplier;

class Owner {
    static int count;
    final Supplier<Integer> lazy = () -> {
        count++;
        return count;
    };
    final Runnable run = new Runnable() {
        @Override
        public void run() {
            count = 0;
        }
    };

    static {
        for (int i = 0; i < 3; i++) count += i;
    }

    {
        count = count > 0 ? 1 : 2;
    }

    static class Nested {
        void nested() {
            count++;
        }
    }

    enum Op {
        ADD {
            int apply(int a, int b) {
                return a + b;
            }
        },
        SUB {
            int apply(int a, int b) {
                int r = a - b;
                return r;
            }
        };

        abstract int apply(int a, int b);
    }
}
