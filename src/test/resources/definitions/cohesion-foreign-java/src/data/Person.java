package data;

import java.util.ArrayList;
import java.util.List;

public class Person implements Named {
    public static final int MAX = 5;
    public static final List<String> ALL = new ArrayList<>();
    private String name;
    public int age;
    public String getName() { return name; }
    public void setName(String n) { name = n; }
    public Person setAge(int a) { this.age = a; return this; }
    public boolean isAdult() { return age > 17; }
    public String full() { return name; }
    public String full(int n) { return name + n; }
    @Override public String getTitle() { return name; }
}
