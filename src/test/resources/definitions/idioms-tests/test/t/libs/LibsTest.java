package t.libs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import org.assertj.core.api.BDDAssertions;
import org.junit.jupiter.api.Test;
import org.mockito.BDDMockito;
import org.mockito.InOrder;
import org.mockito.MockedStatic;

class LibsTest {
    Runnable m = mock(Runnable.class);
    @Test void assertj() {
        assertThat("a").isNotNull().hasSize(1);
        assertThat("a").satisfies(x -> assertThat(x).isNotNull());
    }
    @Test void mockito(InOrder o, MockedStatic<String> s) {
        verify(m).run();
        verify(m, times(2)).run();
        verifyNoMoreInteractions(m);
        o.verify(m).run();
        s.verifyNoInteractions();
        when(m.toString()).thenReturn("x");
    }
    @Test void bdd() {
        BDDMockito.then(m).should().run();
        BDDAssertions.then("a").isNotNull();
        BDDMockito.given(m.toString());
    }
    @Test void own(Page page) {
        page.verify(1);
        page.assertTitle("a").assertEmpty();
        page.open().assertEmpty();
        Runnable r = page::assertEmpty;
    }
    static class Page {
        void verify(int x) { }
        Page open() { return this; }
        Page assertTitle(String t) { return this; }
        Page assertEmpty() { return this; }
    }
}
