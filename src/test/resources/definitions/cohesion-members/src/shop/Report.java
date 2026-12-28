package shop;

import stock.Item;

public abstract class Report {
    final int id = 1;
    private Item item;
    public abstract String getTitle();
    public Item getItem() { return item; }

    private static class Page { int number; }

    interface Format {
        String SEPARATOR = ",";
        String write();
    }
}
