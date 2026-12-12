# JSON and a Markdown summary from the CI command (MTR-163)

The IDE exports JSON (`docs/json-export.md`), but the CI command `stau-metro` wrote only CSV, XML, HTML, SARIF,
SonarQube issues and snapshots, and nothing meant to be read in the pull request itself. This plan adds both outputs.

What exists today (checked in `OutputFormat`, `HeadlessRun`, `QualityGate`, `MarkdownTable`): `OutputFormat` already
takes the longest extension that matches, so `.sonar.json` wins over a new `.json`; the stdout report lists
`QualityGate.Verdict.failures()` worst first, the first `HeadlessRun.MAX_LISTED` (50); `MarkdownTable` escapes the
cells; `PsiSourceLocator` gives the files relative to the project directory, as SARIF writes them.

## JSON

`--output x.json` or `--format json` writes `new JsonExporter(run, profile, ExportContent.ALL, acceptances)`, what
**Export Results...** writes with **Everything** for the same run. A test writes one run both ways and compares the
bytes. Like the IDE export, the Summary of the JSON is not that of a partial run: it is the IDE's file, unchanged.

## Markdown summary

`--output summary.md` (or `.markdown`, or `--format markdown`) writes `export/MarkdownSummaryExporter`:

- A heading with the version, then the project, the scope as the command line gives it (`project`, `module:core`;
  the command always measures the test sources) and the profile, an included one by its English name: the names the
  run keeps follow the language of the plugin.
- With `--changed-since`, a line that the run measured only the changed files and how many; with none measured, that
  line alone takes the place of everything below.
- The global line of the Summary, as stdout prints it.
- The metrics that failed or are partial, in the run and the baseline, as the Summary lists them.
- With `--fail-on-incomplete` and a metric that failed or is partial but no failing value, that the run fails with
  exit code 4, instead of a bare "No value fails."
- The failing values: the same list and limit as stdout. Without a baseline, one table under the heading that stdout
  gives. With one, the values of elements the baseline did not measure (`Severity.NONE` in it: **New**) apart from
  those that went beyond a higher threshold than they were in it (**Worsened**, with an "In the baseline" column),
  each table with the first ones of the shared list and a count of the rest. Without failures, "No value fails."
- The values the acceptances cover, counted; the metrics a baseline could not compare.

Choices:

- **Same selection as stdout.** The exporter takes the verdict of `QualityGate.judge` and the limit, not a list of
  its own. So that the export package does not depend on the CLI, it declares `MarkdownSummaryExporter.FailingValue`,
  which `QualityGate.Failure` implements without code, and a `Gate` record with the rest of the verdict.
  `HeadlessRun` now judges the run before writing the outputs (it prints nothing then) and hands them a `JudgedRun`.
- **English, fixed.** The texts are written by the exporter in English, as the SARIF messages are, not taken from the
  bundles: the bundles follow the language of the plugin, and switching it for one export (`StauLocale.withOverride`)
  is global. Numbers come from `ExportNumbers` (a ratio is a percentage), metric names from the English bundle.
- **Deterministic.** No date or time; the order is that of the verdict, and names in lists are sorted.
- **No mentions.** GitHub links `@user` and `#123` in the text of a comment after rendering it, so a backslash does not
  stop it; a word joiner (U+2060) after an `@` or `#` followed by a letter or digit does, and shows nothing.
- **Drift.** A test compares the English global line with that of the Summary under the English bundle, in every
  case; only "; calculate again", meaningless in CI, is left out.
- **Layering.** `ArchitectureTest` checks that `stau.metro.export` does not use `stau.metro.cli`.
- **Paths.** `path/File.java:42`, relative to the project directory through the same `SourceLocator` as SARIF. GitHub
  does not link plain paths in a comment or a job summary; a link would need the server, repository, commit and the
  path relative to the repository root, which may not be the project directory. Left as text, and the README says so.
- **Not in the IDE.** The summary is about the verdict of the gate (which values fail, with which options), which the
  IDE has no notion of, and the Summary tab already has **Copy All as Markdown** (MTR-169) for its hot spots. No
  "Summary as Markdown" in **Export Results...**.
