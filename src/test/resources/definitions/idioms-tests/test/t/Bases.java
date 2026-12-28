package t;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

abstract class AbstractBase { @Test void base1() { assertTrue(true); } @Test abstract void base2(); }
class InheritsTest extends AbstractBase { void base2() { assertTrue(true); } }
class InheritsAndAdds extends AbstractBase { @Test void base2() { assertTrue(true); } public void testOwn() { } }
interface Contract { @Test default void c() { assertTrue(true); } }
class ContractImpl implements Contract { }
class Plain { public void testLike() { assertTrue(true); } }
