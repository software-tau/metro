package stau.metro.ui.charts;

/// What the map shows and the keyboard moves between: a group (a package, or a file of a package) or an item. Nodes
/// are told apart by identity, not by value: two groups can hold the same items.
sealed interface MapNode permits MapGroup, MapItem {
}
