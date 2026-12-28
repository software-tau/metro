package mb;

public class Cat extends ma.Animal implements ma.Speaker {
    int lives;
    @Override protected void eat() { }
    @Override public void speak() { }
    void pk() { }
}

class Lion extends Cat {
    public int pub;
    @Override public void speak() { }
    @Override public void loud() { }
    Runnable r = new Runnable() { @Override public void run() { } };
}
