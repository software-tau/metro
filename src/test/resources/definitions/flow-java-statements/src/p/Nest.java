package p;

import java.util.List;

class Nest {
    int total;

    void elseIf(int a) {
        if (a > 1) {
            total = 1;
        } else if (a > 2) {
            if (a > 3) total = 2;
        } else {
            if (a > 4) {
                for (int i = 0; i < a; i++) total += i;
            }
        }
    }

    void blocks(int a) {
        {
            total = a;
            {
                total++;
            }
        }
        ;
        l:
        {
            if (a == 0) break l;
        }
    }

    int cases(int a) {
        switch (a) {
            case 1: {
                if (a > 0) {
                    return 1;
                }
            }
            case 2, 3:
            case 4:
                total = 4;
                break;
            default:
        }
        return switch (a) {
            case 5 -> 5;
            case 6 -> {
                while (true) {
                    yield 6;
                }
            }
            default -> throw new IllegalStateException();
        };
    }

    void tries(Object lock) {
        try {
            synchronized (lock) {
                total = 1;
            }
        } catch (IllegalStateException | IllegalArgumentException e) {
            do {
                if (total > 5) continue;
                total++;
            } while (total < 3);
        } catch (RuntimeException e) {
            try {
                lock.wait();
            } catch (IllegalArgumentException | InterruptedException x) {
                throw new RuntimeException(x);
            }
        } finally {
            total = 0;
        }
    }

    Runnable anon(List<String> list) {
        list.forEach(s -> {
            if (s != null) list.forEach(t -> System.out.println(t));
        });
        return new Runnable() {
            int n = total > 0 ? 1 : 2;

            {
                n = 3;
            }

            @Override
            public void run() {
                if (n > 0) {
                    return;
                }
                class Local {
                    {
                        while (n > 0) {
                            n--;
                        }
                    }

                    int get() {
                        return n;
                    }
                }
                new Local().get();
            }
        };
    }

    void loops(int[][] m) {
        outer:
        for (int[] r : m) {
            for (int i = 0, j = 1; i < r.length; i++, j += 2) {
                if (r[i] == j) continue outer;
                if (r[i] < 0) break;
                while (r[i] > 9) {
                    r[i] /= 10;
                    if (r[i] == 7) break outer;
                    switch (r[i]) {
                        case 1:
                            break;
                        case 2:
                            continue;
                    }
                }
            }
        }
    }
}
