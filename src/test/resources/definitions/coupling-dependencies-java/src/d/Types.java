package d;

class Plain {
    static final int LIMIT = 1;
    static int count;
    int size;

    void run() {
    }

    static void start() {
    }
}

class Made {
    Far far() {
        return null;
    }
}

class Far {
    int depth;
}

class Maker {
    Made make() {
        return new Made();
    }
}

class Sub extends Plain {
}

class Box<T> {
    class In {
    }
}

class Fault extends Exception {
}

interface Mark {
}

enum Color { RED, BLUE }

@interface Note {
    Class<?> value() default Object.class;
}

record Pair(Plain first, int second) {
}

@lombok.Builder
class Built {
    int part;
}
