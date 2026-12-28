package n;

public final class Gauge implements m.Meter {
    @Override public Integer convert(Integer item) { return item; }
    @Override public String getTitle() { return ""; }
    @Override public int getUnit() { return 1; }
    @Override public int getScale() { return 1; }
}
