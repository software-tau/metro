package data;

public class Person {
    private String name;
    private int age;
    public String getName() { return name; }
    public String getFullName() { return name + age; }
    public boolean isAdult() { return age > 17; }
}
