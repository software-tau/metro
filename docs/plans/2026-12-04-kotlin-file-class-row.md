# A class row for the Kotlin file class

## Problem

The top-level functions and properties of a Kotlin file are compiled into a class (`p.UtilsKt` for `p/Utils.kt`), and
that class is already a node of the dependency graph: its dependencies count for the classes that use it and for the
package coupling. But it has no row in the classes tab, so a `Utils.kt` with forty functions coupled to half the
project shows nowhere at class level.

## Rule

1. **Which files.** A Kotlin file of the JVM with at least one top-level function or property has a file class row;
   any other file (only classes, type aliases, or nothing) has none. The same test gives the file class its node of
   the graph.
2. **Key.** The qualified name of the facade class, read from the file without resolving
   (`JvmFileClassUtil.getFileClassInfoNoResolve(file).getFacadeClassFqName()`): `p.UtilsKt`, or `p.Strings` with
   `@file:JvmName("Strings")`. The element of the row is the file, which it navigates to. The keys of the method rows
   do not change: the functions of `p/Utils.kt` stay `p.UtilsKt.f()` even with `@file:JvmName`, so that the files of
   a multifile class keep their own keys.
3. **Multifile classes.** The files of a `@file:JvmMultifileClass` share the facade name. Each file gives its own row,
   with the values of its own declarations; when two of them are in a run, the run qualifies their keys with where they
   are declared, as it does any two rows with one key (MTR-30): `m.Multi [app, src, m/First.kt]`. Java sees one class,
   so the graph has one node for all of them, and each row has the dependency values of the whole class.
4. **Its methods.** The method rows that no class row holds: the top-level functions, the accessors with a body of the
   top-level properties and the members of the object expressions and local classes of their initializers and
   delegates (as the members of an object expression of the initialization of a class are part of the class).

## Metrics with a value

- `class.wmc`, `class.ocavg`, `class.ocmax`, and the same three of the cognitive complexity (`class.cognitive-total`,
  `class.cognitive-avg`, `class.cognitive-max`): over its methods (rule 4), as for a class.
- `class.mi-avg`, `class.mi-min`, `class.npath-max`: over its methods with a body, as for a class.
- `class.mpc`: the calls written in the top-level functions and properties that create no object, by the rules of a
  class: those of their local classes and object expressions too, not those of the classes of the file.
- `class.rfc`: the functions and accessors with a body it declares, plus the distinct targets of the calls written in
  the top-level functions and properties, by the rules of a class (not the code of the classes of the file, nor the
  bodies of the object expressions).
- `class.cso`, `class.noac`: the functions and accessors with a body it declares. They are all static and it has no
  supertype, so it inherits nothing and all its concrete operations are added.
- `class.loc`, `class.ncloc`: the lines of the top-level functions and properties, KDoc and preceding comments
  included, each line counted once.
- Every class metric of the dependency map (CBO with and without tests, dependencies, dependents, transitive ones,
  cycles, package dependencies and dependents, level order): the Java computation applied to the node of the file
  class.

The rest stay empty: inheritance (DIT, NOC, subclasses, interfaces, inherited and overridden operations, inherited
attributes), LCOM, attributes, constructors, statements, comments and documentation, Halstead, tests, WOC, ATFD.

## Totals

Package, module and project values do not change: the functions were already counted there (methods, cyclomatic
complexity, lines), and the class counts walk the classes of the file, which the file class is not. The golden file of
every metric value only gains the rows of the file classes.

## Editor

The hints and the threshold inspection leave the row out: it has no declaration to hang from.
