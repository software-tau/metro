package use;

import data.Employee;
import data.Named;
import data.Op;
import data.Person;
import data.Point;
import java.util.function.Function;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

public class Client {
    private Person p = new Person();
    int own;
    Client(Person q) { own = q.age; }
    int direct() { return p.getName().length() + p.age; }
    void write() { p.setName("x"); p.getName(); }
    boolean functional() { return p.isAdult(); }
    int constants() { return Person.MAX + Named.SIZE; }
    int statics() { return Person.ALL.size(); }
    void chained() { p.setAge(3).full(); p.full(1); }
    void reference() {
        Function<Person, String> f = Person::getName;
        f.apply(p);
        Predicate<Person> g = Person::isAdult;
    }
    int inherited(Employee e) { return e.getPay() + e.age + e.getName().length(); }
    void operations(Employee e, Named n) { e.work(); e.isAdult(); e.full(); n.width(); n.getTitle(); Named.calc(); }
    int component(Point q) { return q.x() + q.z() + q.twice(); }
    int pattern(Object o) { return o instanceof Point(int x, int y, _) ? x + y : 0; }
    int computedPattern(Object o) { return o instanceof Point(_, _, int z) ? z : 0; }
    int constantBody() { return Op.PLUS.apply(1) + Op.MINUS.apply(2) + Op.PLUS.twice(3); }
    int lambda() { IntSupplier s = () -> p.age; return s.getAsInt(); }
    int nested(Nested n) { return n.w + n.getW(); }

    static class Nested {
        private int w;
        int getW() { return w; }
    }
}

class Heir extends Person {
    int own() { return age + getName().length(); }
    boolean up() { return isAdult(); }
    int mixed(Point q) { return age + q.y(); }
}
