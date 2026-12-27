package stau.metro.core;

/// What a part of the value of a metric is, for the views that list them ([PartCollector]) to say why it counts. The
/// same in every language: a Kotlin `when` is a [#SWITCH].
public enum PartKind {
    /// What a piece of code is worth before anything in it counts
    BASE,
    /// A method, which adds its own value to that of its class
    METHOD,
    IF,
    ELSE_IF,
    ELSE,
    LOOP,
    SWITCH,
    /// A `case` or a group of them, or an entry of a Kotlin `when`
    CASE,
    /// The condition after the pattern of a `case` or of an entry of a Kotlin `when`
    GUARD,
    /// `a ? b : c`
    CONDITIONAL,
    /// The Kotlin `a ?: b`
    ELVIS,
    TRY,
    CATCH,
    FINALLY,
    SYNCHRONIZED,
    /// A series of the same logical operator; the element is the operator that starts it
    OPERATOR_SERIES,
    /// The operators of a chain of `&&` or of `||`, one by one; the element is the whole chain
    OPERATORS,
    /// A `break` or `continue` with a label
    LABELED_JUMP,
    /// The first call of a method to itself
    RECURSION,
    LAMBDA,
    /// A function inside another one
    LOCAL_FUNCTION,
    /// A local or anonymous class, or an object expression
    LOCAL_CLASS,
    INITIALIZER,
    /// A block of braces that belongs to no statement
    BLOCK
}
