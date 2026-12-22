# Named design smells in the Summary

## Goal

The **Design smells** profile measures what the detection strategies of Lanza and Marinescu need, but the reader has
to combine the thresholds with the rules in its help. The Summary names the smell instead: **God Class**, **Feature
Envy**, **Brain Method**, **Intensive Coupling** or **Dispersed Coupling**, with the values that make it one.

[The plan of those metrics](2026-12-12-lanza-marinescu.md) left out a composite metric, which would calculate the
metrics of each rule again. Nothing is calculated here: the rules read the values of a run that has ended.

## The rules

Those of the help of the profile, with the limits of the book and not the thresholds of the profile, so that a smell
means the same in every project:

| Id | Level | Rule |
| --- | --- | --- |
| `god-class` | Class | `class.atfd` > 5, `class.wmc` ≥ 47 and `class.tcc` < 33 % |
| `feature-envy` | Method | `method.atfd` > 5, `method.laa` < 33 % and `method.fdp` ≤ 5 |
| `brain-method` | Method | `method.loc` > 65, `method.cc` ≥ 4, `method.nbd` ≥ 3 and `method.noav` > 7 |
| `intensive-coupling` | Method | `method.cint` > 7 and `method.cdisp` < 50 %, or `method.cint` > 5 and `method.cdisp` < 25 %; with `method.nbd` > 1 |
| `dispersed-coupling` | Method | `method.cint` > 7, `method.cdisp` ≥ 50 % and `method.nbd` > 1 |

- A rule is judged only when none of its metrics failed or is partial in the run: a partial WMC could hide a God
  Class, or a partial TCC invent one. The other rules are judged all the same.
- An element without a value for one of the metrics does not have the smell: a class with too few methods for TCC, or
  a method that calls nothing foreign, which has no CDISP. A metric that was not calculated has no values, so this
  covers it too.
- It does not depend on the name of the profile: any profile that measures the metrics of a rule names its smell.
- An element can have several smells. They are listed in the order of the table.

## Elements with a smell that are no hot spot

They are **not added to the Summary**: that would change the counts, the baseline and what teams see for a profile
they tuned. The hot spots stay the elements beyond a threshold, and a smell is something said of one of them.

With the reference thresholds this leaves out almost nothing, as each rule needs a value that is already beyond one:

| Smell | The value that makes it a hot spot |
| --- | --- |
| God Class | ATFD > 5 (warning above 5) |
| Feature Envy | LAA < 33 % (warning below 33 %) |
| Brain Method | NOAV > 7 (warning above 7) |
| Dispersed Coupling | CINT > 7 (warning above 7) |
| Intensive Coupling | CINT > 7, but **not** with the second half of its rule |

The gap is an Intensive Coupling of CINT 6 or 7 with all the calls to one class, whose CINT is below its threshold and
which is a hot spot only if something else is (NBD warns above 3). Lowering the threshold of `method.cint` in the
catalog would change the hot spots of every run, so it stays, and the help of the profile says that the Summary names
the smells of the hot spots only and that a copy of the profile with CINT above 5 lists these too.

## What it shows

A **Smells** column after **Category**, only when some hot spot has a smell: with the other profiles the Summary is as
it was.

- The cell has the names of the smells of the element: "God Class", or "Feature Envy, Brain Method".
- The tooltip has a line for each, with the values: "God Class: ATFD 12 > 5, WMC 61 ≥ 47, TCC 18.00% < 33.00%". For
  Intensive Coupling, those of the half of the rule that the method meets, the first one when it meets both.
- The methods are folded under their class, so their smells would not be seen. The row of a class also says how many
  its methods have, as **Explanation** does with the methods beyond a threshold: "God Class · in methods: 2". Its
  tooltip counts them by name.
- **Sorting** by the column puts first the rows with the most smells, those of the methods of a class included; ties
  keep the default order, the worst first. The speed search of the table finds the names, so typing "God" goes from
  one God Class to the next; there is no separate filter.
- **Accepted hot spots**: a smell is seen when its row is. Accepting one value of an element does not take its smell
  away, as the smell says something of the element and not of that value.
- **Comparisons** do not mark a smell as new or gone in this version.

## Exports

- **JSON**: `smells`, the ids of the smells of a hot spot, only when it has some, as `commits`. The values are in
  `levels`. The version of the layout does not change, as it only gains a member.
- **HTML**: the column of the Summary, with the explanation in the `title` of the cell, and a line for each smell
  found that says its rule.
- **Copy as Markdown**: the column, as any other.
- **Markdown summary of the CI command**: a line with how many hot spots have each smell, and a **Smells** column in
  the tables of the values that fail when an element listed in them has one. A list of every smell would repeat, in
  each pull request, those that the project already had. In English, as the rest of that file.
- CSV, XML, SARIF and SonarQube do not change: their rows are values beyond a threshold, not elements.

The exit codes and what the command prints do not change.

## Design

All in `stau.metro.hotspots`, without PSI or Swing:

- `DesignSmell`, an enum: the id, the level and the rule as data (alternatives, each a list of conditions on a
  metric), so that the code, the texts and the tests read the same rule.
- `DetectedSmell`: a smell of an element with the values that met its rule.
- `SmellFinder`: judges the rules of a run that can be judged, for one element at a time.
- `SmellTexts`: names, explanations and counts.
- `HotSpot` gains its smells, and `HotSpotFinder` fills them in. Every reader of the hot spots has them without
  another argument, and no counts depend on them.

## Tests

- Each rule at each of its limits and just past it, on both sides, and both halves of Intensive Coupling.
- A metric not calculated, failed, partial, or without a value for the element; an element with two smells; a rule
  that cannot be judged next to one that can.
- The reference thresholds make a hot spot of every smell except that of CINT 6 or 7.
- The help of the profile, in both languages, has the name, the metrics and the limits of each rule.
- Java and Kotlin classes measured with the `design-smells` profile.
- The hot spots, their order and their counts are the same with smells and without them.
- The column: present only with smells, its texts, tooltip, sort and class rows, and its place next to **Commits**.
- JSON, HTML and the Markdown summary with and without smells.
