package a;

import org.junit.Test;

public class BaseTest {
    @Test
    public void counts() {
        int i = 0;
        while (i < 2) { if (i == 1) System.out.println(i); i++; }
    }
}
