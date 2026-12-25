# Hot spots as issues: SARIF, SonarQube and GitLab

Stau Metro can write its hot spots, the values beyond a threshold, as issues that other tools show next to the rest of
their analysis:

- **SARIF 2.1.0** (Static Analysis Results Interchange Format), which GitHub code scanning and the SARIF viewers read.
  The file name ends in `.sarif`.
- **The generic format of external issues of SonarQube**, the JSON file that the analysis property
  `sonar.externalIssuesReportPaths` imports, in its layout of SonarQube 10.3 and later (with `rules`). The file name
  ends in `.sonar.json`; a `.json` file can be one too, chosen in the export dialog.
- **The report of GitLab Code Quality**, the JSON file that a job declares in `artifacts:reports:codequality`. The file
  name ends in `.codequality.json`; a `.json` file can be one too, chosen in the export dialog.

They are written by **Export Results...** in the results tool window, and by the headless command with `--output
<file>.sarif`, `--output <file>.sonar.json` and `--output <file>.codequality.json` (or `--format sarif`, `--format
sonar` and `--format codequality`; see [Use in CI](../README.md#use-in-ci)). They have only the hot spots, the same as
the Summary: the export dialog asks for no content (everything, the rows shown or the Summary), and the filter of the
tables makes no difference.

The hot spots accepted in the baseline of the project (`.idea/stau-metro-baseline.xml`) are not open issues, as the
Summary does not show them (see [Accepted hot spots](#accepted-hot-spots)).

## What an issue is

Each metric of each hot spot beyond a threshold is an issue, in the order of the Summary (worst first):

| | SARIF | SonarQube | GitLab |
| --- | --- | --- | --- |
| Rule | `ruleId` and `ruleIndex`: a rule of `tool.driver.rules` | `ruleId`: a rule of `rules` | `check_name` |
| Level | `level`: `error` beyond an error threshold, `warning` beyond a warning one | The severity of the rule (see below) | `severity`: `major` beyond an error threshold, `minor` beyond a warning one |
| Message | `message.text` | `primaryLocation.message` | `description` |
| Place | `locations[0].physicalLocation`: `artifactLocation.uri` with `uriBaseId` `%SRCROOT%`, and `region.startLine` and `endLine` | `primaryLocation.filePath` and `textRange.startLine` and `endLine` | `location.path` and `location.lines.begin` |
| Identity | `partialFingerprints` | None: SonarQube tracks the issues itself | `fingerprint` |

The message says the element, the metric, the value and the threshold, in English:

```text
shop.Cart.total(): Cyclomatic Complexity (v(G)) is 31, above the error threshold of 20.
shop.Cart: Javadoc Method Coverage (JdocMthCov) is 25%, below the warning threshold of 50%.
```

The message is for people: its values have two decimals at most, and a ratio is a percentage, as in the results table.
A value so near its threshold that it would read as the threshold itself has the decimals that tell them apart
(`20.004, above the warning threshold of 20`), and one at the limit up to which its metric counts is more than that
limit (`NPath Complexity (NPath) is more than 1000000000`). The numbers do not depend on the locale. SARIF has the exact
value apart, in the `properties` of the result.

### Rules

There is a rule for each metric that has an issue. Its id is the stable identifier of the metric (`method.cc`), the same
as in the XML, CSV and JSON exports, and its texts are in English, whatever the language of the IDE or of the plugin:

- SARIF: `shortDescription.text` is the name and the abbreviation of the metric (`Cyclomatic Complexity (v(G))`),
  `fullDescription.text` the summary of the metric from its help (`Number of independent paths through the method.`),
  `defaultConfiguration.level` is `warning`, and `properties` has the level of the metric (`metricLevel`: `Method`,
  `Class`...) and the tags `maintainability` and `metrics`.
- SonarQube: `name` and `description` are the same texts, `engineId` is `stau-metro`, and the rule is a maintainability
  issue (`impacts`, for the Multi-Quality Rule mode; `type` `CODE_SMELL`, for the Standard Experience). Its
  `cleanCodeAttribute` is `FOCUSED` for every metric: size, complexity and coupling beyond a threshold say that a piece
  of code does too much. SonarQube 10.3 to 10.7 require the field; it is optional in later versions.
- GitLab: the format has no rules, only the id in the `check_name` of each issue.

The format of SonarQube puts the severity in the rule, not in each issue. The rule of a metric is of high severity
(`HIGH`; `CRITICAL` in the Standard Experience) when one of its issues is beyond an error threshold, and of medium
severity (`MEDIUM`; `MAJOR`) when all of them are beyond a warning threshold only. The message of each issue says
which threshold it is beyond.

### Places

In SARIF and SonarQube the file of an issue is relative to the root of the project, the directory that the IDE opened,
or the one given to the headless command, with `/` between directories:

- In SARIF the path is a relative URI (`src/main/java/shop/Cart.java`, with spaces and other characters
  percent-encoded) against the base `%SRCROOT%`. The run declares the base in `originalUriBaseIds`, but does not say
  where it is on the machine that wrote the file, so that the file can be shared. GitHub code scanning resolves it
  against the checkout of the repository.
- In SonarQube the path is relative to the project base directory of the analysis (`sonar.projectBaseDir`).

So the project should be opened at the root of the repository (or of the SonarQube project). If it is opened in a
subdirectory, the paths are relative to that subdirectory, and the readers will not find the files: point
`checkout_path` of the GitHub upload, or `sonar.projectBaseDir`, at that subdirectory.

GitLab has no such option: it looks for the files from the root of the repository only. So in its report the path starts
at **the root of the Git repository** that the project is in, the nearest directory with a `.git` from that of the
project up: `services/shop/src/main/java/shop/Cart.java` for a project in `services/shop`. If the project is in no Git
repository, as in a copy of the sources without `.git`, the path is relative to the project, as in the other formats.

The lines go from the start of the declaration of the element (its annotations and modifiers, not the comment that
documents it) to its end: the whole method, the whole class. The report of GitLab has the first one only. A Kotlin
declaration is placed where it is written; the top-level functions of a Kotlin file (the class `KKt` of `K.kt`) are
placed in the whole file.

### What is left out

The three formats place each issue in a file, so **the hot spots that have no file of their own are left out**: those of
packages, modules, file types and the project. (They could have been placed in a file that stands for them, such as
`package-info.java`, but most packages have none, and an issue placed in an arbitrary file of a package or of the
project would be misleading.) The SARIF run counts them in `properties.hotSpotsWithoutLocation`; the Summary, the HTML
report and the JSON export still have them. The files of SonarQube and GitLab have no place to count them.

Also left out are the elements whose file is outside the root of the project, and every hot spot of results that were
opened from a snapshot, which do not keep the elements of the code: export the results of a calculation.

### Accepted hot spots

A value that an acceptance of the project covers, written by **Accept...** or **Create Baseline from This Run** in
`.idea/stau-metro-baseline.xml`, is left out of the three formats, as the Summary leaves it out, whether the file is
written by **Export Results...** or by the headless command, which both read the acceptances of the project. A metric
whose every issue is accepted has no rule, and the severity of a rule counts only the issues that are left.

SARIF has `suppressions` for this, but GitHub code scanning ignores them and would open an alert for a suppressed
result; without the result, it closes as fixed the alert that a value had before it was accepted. GitLab shows it as
resolved in the merge request that accepts it.

A value worse than the one accepted is a hot spot again, as in the Summary: it is a SARIF result and an issue of
SonarQube and GitLab. A hot spot without a file whose every value is accepted is not counted in
`hotSpotsWithoutLocation`.

## SARIF

```json
{
  "$schema": "https://json.schemastore.org/sarif-2.1.0.json",
  "version": "2.1.0",
  "runs": [
    {
      "tool": {
        "driver": {
          "name": "Stau Metro",
          "version": "0.1.6",
          "informationUri": "https://github.com/software-tau/metro",
          "rules": [
            {
              "id": "method.cc",
              "shortDescription": {"text": "Cyclomatic Complexity (v(G))"},
              "fullDescription": {"text": "Number of independent paths through the method."},
              "defaultConfiguration": {"level": "warning"},
              "properties": {"metricLevel": "Method", "tags": ["maintainability", "metrics"]}
            }
          ]
        }
      },
      "originalUriBaseIds": {
        "%SRCROOT%": {
          "description": {"text": "The root directory of the project."}
        }
      },
      "results": [
        {
          "ruleId": "method.cc",
          "ruleIndex": 0,
          "level": "error",
          "message": {"text": "shop.Cart.total(): Cyclomatic Complexity (v(G)) is 31, above the error threshold of 20."},
          "locations": [
            {
              "physicalLocation": {
                "artifactLocation": {"uri": "src/main/java/shop/Cart.java", "uriBaseId": "%SRCROOT%"},
                "region": {"startLine": 12, "endLine": 40}
              },
              "logicalLocations": [
                {"fullyQualifiedName": "shop.Cart.total()", "kind": "function"}
              ]
            }
          ],
          "partialFingerprints": {
            "primaryLocationLineHash": "fe3e86cb1d380718:1",
            "stauMetroElement/v1": "method.cc|Method|shop.Cart.total()"
          },
          "properties": {"value": 31, "threshold": 20, "side": "above", "metricLevel": "Method"}
        }
      ],
      "properties": {
        "project": "shop",
        "scope": "Whole project",
        "profile": "Default",
        "hotSpotsWithoutLocation": 2
      }
    }
  ]
}
```

- `partialFingerprints` identifies a hot spot across runs whatever its lines: `stauMetroElement/v1` is the metric, the
  level and the element, and `primaryLocationLineHash`, the only one that GitHub code scanning matches its alerts by, is
  a hash of it. See [how the alerts are matched](#how-github-matches-the-alerts).
- `properties` of a result has the value and the threshold as plain numbers (a ratio as a fraction, as in the JSON
  export), the side of the threshold (`above` or `below`) and the level of the element. A value that is not a finite
  number has `value` `null` and `nonFinite` (`Infinity`, `-Infinity` or `NaN`).
- `logicalLocations[0].kind` is `function` for a method and `type` for a class or an interface.

### Uploading to GitHub code scanning

The headless command writes the SARIF file; the action `github/codeql-action/upload-sarif` uploads it, and the hot spots
appear as code scanning alerts. In a pull request, GitHub annotates only the new alerts whose lines are all in the diff.
The job needs the permission `security-events: write`. In a private repository, it also needs `actions: read`, and the
repository needs GitHub Code Security, a paid product. The user help has the whole job in [Metrics in
GitHub](https://metro.stau.me/en/guide/github#hot-spots-as-code-scanning-alerts); the steps are:

```yaml
      - name: Calculate the metrics
        run: |
          "$RUNNER_TEMP/idea/bin/idea.sh" stau-metro "$GITHUB_WORKSPACE" \
            --profile "$GITHUB_WORKSPACE/config/metrics-profile.xml" \
            --output "$GITHUB_WORKSPACE/build/metrics/metrics.sarif"

      - name: Upload the hot spots to code scanning
        if: always() && hashFiles('build/metrics/metrics.sarif') != ''
        uses: github/codeql-action/upload-sarif@v4
        with:
          sarif_file: build/metrics/metrics.sarif
          category: stau-metro
```

`always()` uploads the alerts also when the command fails the build because of a threshold, and `hashFiles` skips the
step when the command ended without writing the file.

GitHub rejects a file with more than 25,000 results and shows only the 5,000 most severe: a project with more hot spots
needs a smaller scope or higher thresholds.

#### How GitHub matches the alerts

An alert is the same in the next upload when its rule and its `primaryLocationLineHash` are the same, so it stays, and
stays dismissed if it was, when the lines of the element move or its text changes. It is another alert when the name,
the class, the package or the types of the parameters of the element change.

- The upload action computes its own hash from the text where the element starts and warns, for each result, "Calculated
  fingerprint of ... but found existing inconsistent fingerprint value". It keeps the one of the file, and the upload is
  right.
- Up to version 0.1.5 the file had no `primaryLocationLineHash`, and GitHub used the hash of the action. The first
  upload with a later version closes those alerts and opens them again as new ones, the dismissed ones too: dismiss them
  again.

## SonarQube

```json
{
  "rules": [
    {
      "id": "method.cc",
      "name": "Cyclomatic Complexity (v(G))",
      "description": "Number of independent paths through the method.",
      "engineId": "stau-metro",
      "cleanCodeAttribute": "FOCUSED",
      "type": "CODE_SMELL",
      "severity": "CRITICAL",
      "impacts": [
        {"softwareQuality": "MAINTAINABILITY", "severity": "HIGH"}
      ]
    }
  ],
  "issues": [
    {
      "ruleId": "method.cc",
      "primaryLocation": {
        "message": "shop.Cart.total(): Cyclomatic Complexity (v(G)) is 31, above the error threshold of 20.",
        "filePath": "src/main/java/shop/Cart.java",
        "textRange": {"startLine": 12, "endLine": 40}
      }
    }
  ]
}
```

Import it in the analysis, with the project base directory at the root of the project that Stau Metro measured:

```sh
sonar-scanner -Dsonar.externalIssuesReportPaths=build/metrics/metrics.sonar.json
```

or `sonar.externalIssuesReportPaths=build/metrics/metrics.sonar.json` in `sonar-project.properties` (with Gradle or
Maven, the property of the same name of the SonarQube plugin). SonarQube shows the issues of files it analyses; it
ignores those of files it does not index.

## GitLab Code Quality

```json
[
  {
    "description": "shop.Cart.total(): Cyclomatic Complexity (v(G)) is 31, above the error threshold of 20.",
    "check_name": "method.cc",
    "fingerprint": "fe3e86cb1d380718f1555554a132d5fd8c30ea7a019b119ee2fbfdf297727656",
    "severity": "major",
    "location": {
      "path": "src/main/java/shop/Cart.java",
      "lines": {"begin": 12}
    }
  }
]
```

A run without hot spots writes an empty array, `[]`. The
[format of GitLab](https://docs.gitlab.com/ci/testing/code_quality/#code-quality-report-format) has five severities;
`info`, `critical` and `blocker` are not used, since a threshold has only two levels.

A job of `.gitlab-ci.yml` declares the file as its report, and GitLab reads it when the job ends, also when the command
fails the job because of a threshold:

```yaml
  artifacts:
    reports:
      codequality: build/metrics/metrics.codequality.json
```

The user help has the whole job in [Metrics in GitLab](https://metro.stau.me/en/guide/gitlab). The name of the file is
free. With one that does not end in `.codequality.json`, such as the `gl-code-quality-report.json` of the examples of
GitLab, give `--format codequality`, which allows a single `--output`: by its extension alone it would be the [JSON
export](json-export.md) of the results, which GitLab cannot read.

### How GitLab compares the reports

A merge request shows the issues that its report has and that of the target branch does not, and those that are gone.
GitLab takes the report of the target branch from [its
pipeline](https://docs.gitlab.com/ci/testing/#baseline-pipeline-selection) at the commit where the branch left it, or at
its tip with merged results pipelines, so the job has to run on the target branch too:

- When that pipeline has no report, every issue shows as new. That happens in the merge request that adds the job, and
  in the branches that left before it until they are rebased.
- When there is no pipeline at all to compare with, as in a repository whose first job is this one, GitLab shows no
  issue.

Two issues are the same when their `fingerprint` is the same, and nothing else counts. It is a hash of the metric, the
level and the element (`method.cc|Method|shop.Cart.total()`), the identity that SARIF has in `stauMetroElement/v1`, with
the directory of the project in the repository before it when it is not the root (`services/shop|method.cc|...`):

- An issue is the same when the lines of the element move, its text changes or its file goes to another module. It is a
  new one, and the old one is resolved, when the name, the class, the package or the types of the parameters of the
  element change, or the directory of the project.
- An element of the same name in another module or source root changes it too, when it appears or goes away: while there
  are two, each has its module in its name (`shop.Cart.total() [app]`). So does an anonymous or local class before
  another one in the same class, since they are told apart by a number (`shop.Cart$1`).
- An issue is also the same when its value gets worse: the merge request does not show it. The command fails the job
  when a warning becomes an error, with the thresholds or with `--compare-with`. A value that grows without going
  beyond another threshold shows only if it had been accepted (see [Accepted hot spots](#accepted-hot-spots)): worse
  than accepted, it is an issue again, and a new one for GitLab.
- A report of only part of the project, as that of `--changed-since`, shows as resolved every issue of the files that it
  did not measure: write the report from runs of the whole project, on the branch and on its target.

GitLab puts together the reports of all the jobs of a pipeline, so a repository with several projects can have a job for
each one.
