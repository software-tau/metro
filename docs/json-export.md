# JSON export

**Export Results...** writes this file when the format chosen is JSON, for which it proposes a name that ends in
`.json`. The CI command writes it with `--output <file>.json`, or with `--format json` for a name with another ending, as
an export of everything (see [Use in CI](../README.md#use-in-ci)). The file is meant for scripts: nothing in it depends
on the language of the IDE or on the locale (the display names of the metrics, which are translated, are not written),
the numbers are plain, and every metric has the stable identifier that the `id` of the XML export and the second header
line of the CSV export have too.

Try it with `jq`:

```sh
jq . metrics.json                                        # is it valid JSON?
jq -r '.summary.hotSpots[] | "\(.severity) \(.element)"' metrics.json
jq -r '.summary.hotSpots | map(select(.commits)) | sort_by(-.commits)[] | "\(.commits) \(.element)"' metrics.json
jq '.levels[] | select(.level == "Method") | .elements[] | select(.values["method.cc"].severity == "error") | .name' metrics.json
```

## Which part is written

The export dialog asks, under **Content:**, for every format (CSV, XML, HTML and JSON):

| Choice | What the file has |
| --- | --- |
| Everything (`all`) | The tables of every level, with every row. JSON and HTML also have the Summary. CSV and XML, as always, only the tables. |
| Only the rows shown (`shown-rows`) | The rows each table shows now. From a Summary with filters, only the rows of the hot spots that it shows, in the tables of their levels. With **Show Only Changed Rows** on, only the rows that changed. With **Show Only Rows Beyond a Threshold** on, only the rows that have a warning or an error (when the results are compared with a snapshot, also those that had one in it), leaving out those whose warnings are all accepted in the baseline unless **Show Accepted Hot Spots** is on; and, in a tab with text in its **Filter by name** field, only the rows that match it. Without filters, every row. No Summary. |
| Only the Summary (`summary`) | The hot spots, the elements beyond a threshold, worst first, and no tables. |

The export writes the results the tables show. While they wait for an update, after a new calculation or a change of
the filters, it writes those they still show; **Export Results...** is off until the first results of a tab are shown.

The hot spots are the same with the filter on or off. In JSON the choice is the `run.content` member; in XML it is the
`content` attribute of the root, which `all` does not have; CSV has nowhere for it, and the header line of the hot spots
tells them from the tables.

## Layout of the JSON file

Version 1. Every member below is always there, in this order, except where it says otherwise. A reader should ignore
members it does not know: a member that is added does not change the version. The version goes up when a member is
removed or renamed, or when it changes its meaning.

```json
{
  "format": {"name": "stau-metro", "version": 1},
  "run": {
    "project": "shop",
    "scope": "Whole project",
    "profile": "Default",
    "timestamp": "2026-12-04T10:15:30+01:00",
    "pluginVersion": "0.1.6",
    "content": "all",
    "partialMetrics": ["class.opavg"],
    "failedMetrics": []
  },
  "metrics": [
    {
      "id": "method.cc",
      "level": "Method",
      "abbreviation": "v(G)",
      "aggregation": "sum",
      "thresholds": [
        {"level": "warning", "side": "above", "value": 10, "source": "reference"},
        {"level": "error", "side": "above", "value": 20, "source": "reference"}
      ]
    }
  ],
  "levels": [
    {
      "level": "Method",
      "elements": [
        {"name": "shop.Cart.total()", "values": {"method.cc": {"value": 31, "severity": "error"}}}
      ]
    }
  ],
  "summary": {
    "hasThresholds": true,
    "elementCount": 1,
    "hotSpots": [
      {
        "level": "Method",
        "element": "shop.Cart.total()",
        "severity": "error",
        "crossings": [
          {"metric": "method.cc", "value": 31, "severity": "error", "side": "above", "limit": 20, "excess": 0.55}
        ]
      }
    ]
  }
}
```

### `format`

| Member | Meaning |
| --- | --- |
| `name` | Always `stau-metro`. |
| `version` | The version of this layout, a whole number: `1`. |

### `run`

| Member | Meaning |
| --- | --- |
| `project` | The name of the project, or `null` when it is not known. |
| `scope` | The name of the scope that was measured, or `null` when it is not known. |
| `profile` | The name of the profile of the run. |
| `timestamp` | When the run was made, ISO 8601 with the offset from UTC, to the second. |
| `pluginVersion` | The version of Stau Metro that wrote the file, or `unknown`. |
| `content` | `all`, `shown-rows` or `summary`, as in the table above. |
| `partialMetrics` | The ids, sorted, of the metrics that failed on some file: their values leave those files out. |
| `failedMetrics` | The ids, sorted, of the metrics that failed as a whole: they have no values. |

### `metrics`

The metrics that have values, by level and then by id. For `summary` only those that have a hot spot.

| Member | Meaning |
| --- | --- |
| `id` | The stable identifier of the metric, such as `method.cc`; it never changes once released. It is unique: it says the level too. |
| `level` | The level of the metric: `Method`, `Class`, `Interface`, `Package`, `Module`, `FileType` or `Project`. |
| `abbreviation` | The short name of the metric, such as `v(G)`. Several metrics of different levels can have the same one. |
| `aggregation` | How the values of several rows combine: `sum` (counts), `average`, `ratio` or `none`. The values of a `ratio` metric are fractions, `0.25`, not percentages. A `package-recursive.*` metric has `sum` or `ratio` too, but do not combine its rows: each package already includes its subpackages. |
| `thresholds` | The thresholds the profile applies to the metric, in the units of its values (a fraction for a `ratio`); empty when it has none. |

Each threshold has `level` (`warning` or `error`), `side` (`above`: a value greater than the threshold crosses it;
`below`: a smaller one does), `value` and `source` (`reference` for the one of the metrics catalog that the profile
inherits, `profile` for one the profile sets).

### `levels`

Only in `all` and `shown-rows`. One entry for each level that has values, in the order `Method`, `Class`, `Interface`,
`Package`, `Module`, `FileType`, `Project`, each with `level` and the `elements` that were measured, sorted by name.

An element has its `name` (the qualified name of a class, interface or package, the signature of a method, the name of
a module or of a file type, `project` for the project) and `values`, an object with the id of each metric that has a
value for the element:

| Member | Meaning |
| --- | --- |
| `value` | The value as a plain JSON number: a whole number for a count, no grouping, no exponent, `.` as the decimal separator. `null` when the value is not a finite number. |
| `nonFinite` | Only when `value` is `null`: `NaN`, `Infinity` or `-Infinity`. |
| `severity` | `none` when the metric has no thresholds, `ok`, `warning` or `error`, by the thresholds in `metrics`. |

### `summary`

Only in `all` and `summary`.

| Member | Meaning |
| --- | --- |
| `hasThresholds` | Whether some metric of the run has thresholds. When it is `false` the list of hot spots is empty because nothing can be beyond a threshold, not because the code is fine. |
| `elementCount` | The number of elements measured, in every level. |
| `acceptedCount` | The number of elements beyond a threshold whose every value beyond one is accepted in the baseline of the project (`.idea/stau-metro-baseline.xml`), and so are not in `hotSpots`. |
| `commitsSince` | Only when the commits that changed the files of the hot spots were counted: the day they are counted from, as `2025-12-22`. The Summary counts them in a project that uses Git, unless its settings say not to, and the export writes those it shows at that moment. The CI command does not count them. |
| `hotSpots` | The elements beyond a threshold, worst first: by severity, then by how far beyond. Each has `level`, `element` (its name, as in `levels`), the worst `severity` (`warning` or `error`) and its `crossings`, worst first. As in the Summary, a value accepted in the baseline of the project is left out, and an element left without crossings with it; a value worse than the one accepted is kept. With `commitsSince`, `commits` is the number of commits that changed the file of the element since that day, without the merges; an element without a count, such as a package or a file that is not in a repository, does not have it. `smells`, only in an element that has some, is the list of the ids of its [design smells](#design-smells). |

A crossing is one metric of the element beyond a threshold: `metric` (its id), `value` (with `nonFinite`, as above),
`severity`, `side` and `limit` of the threshold it crosses, and `excess`, the distance beyond the limit relative to it:
`(value - limit) / |limit|` for `above` and `(limit - value) / |limit|` for `below`, or the plain distance when the limit
is 0 (`null` when it is not finite). A plain distance does not compare with the others, so those crossings go after the
rest of their severity, in an element and in the order of the hot spots.

The **Priority** of the Summary is not written: it is the `excess` of the first crossing, the worst one, multiplied by
the `commits`.

### Design smells

The ids in `smells`, which never change once released, by the detection strategies of Lanza and Marinescu
(_Object-Oriented Metrics in Practice_). The limits are always these, whatever the thresholds of the profile:

| Id | Level | Rule |
| --- | --- | --- |
| `god-class` | `Class` | `class.atfd` > 5, `class.wmc` ≥ 47 and `class.tcc` < 0.33 |
| `feature-envy` | `Method` | `method.atfd` > 5, `method.laa` < 0.33 and `method.fdp` ≤ 5 |
| `brain-method` | `Method` | `method.loc` > 65, `method.cc` ≥ 4, `method.nbd` ≥ 3 and `method.noav` > 7 |
| `intensive-coupling` | `Method` | `method.cint` > 7 and `method.cdisp` < 0.5, or `method.cint` > 5 and `method.cdisp` < 0.25; with `method.nbd` > 1 |
| `dispersed-coupling` | `Method` | `method.cint` > 7, `method.cdisp` ≥ 0.5 and `method.nbd` > 1 |

A rule is judged only when the run has all its metrics and none of them failed or is partial. The included profile that
measures them all is **Design smells** (`design-smells`). For example, the God Classes:

```sh
jq -r '.summary.hotSpots[] | select(.smells // [] | index("god-class")) | .element' metrics.json
```

## The other formats

The tables of the CSV and XML exports are as they were before (the XML root also has `content` unless it is `all`).

For `summary`:

- **CSV**: after the first line (profile and time stamp), a header line `Element,Level,Metric,Severity,Value,Side,Limit,Excess`
  and a line for each crossing, hot spots worst first. `Metric` is the id of the metric. It uses the separator the
  dialog asks for.
- **XML**: instead of the `METRIC` elements, a `HOTSPOT` for each hot spot (`category`, `measured` and the worst
  `severity`) with a `CROSSING` for each crossing (`id`, `abbreviation`, `value`, `severity`, `side`, `limit` and
  `excess`). The numbers are written as the `value` of a `VALUE` is.
- **HTML**: the Summary section, with the commits and the priority when they were counted and the design smells when there are some, and no tables; for `shown-rows`, the tables and no Summary. The header says which.

The hot spots can also be written as issues for other tools, in SARIF or in the formats of SonarQube and GitLab Code
Quality: see [issues-export.md](issues-export.md).
