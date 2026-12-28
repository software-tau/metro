package data;

public class Employee extends Person {
    private int pay;
    public int getPay() { return pay; }
    public void work() { pay++; }
}
