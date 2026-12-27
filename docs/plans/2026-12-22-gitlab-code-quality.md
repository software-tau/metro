# Hot spots in GitLab Code Quality

## Goal

The hot spots are exported as SARIF, for GitHub code scanning, and as external issues of SonarQube. GitLab reads
neither for its own report of a merge request, **Code Quality**, so a team on GitLab has no way to see them there. The
command and **Export Results...** write that report too.

## The format

A single JSON array with an object for each issue, without a byte order mark
([Code Quality report format](https://docs.gitlab.com/ci/testing/code_quality/#code-quality-report-format)):

| Field | Value |
| --- | --- |
| `description` | The message of SARIF and SonarQube (`HotSpotIssues#message`) |
| `check_name` | The id of the metric (`method.cc`) |
| `fingerprint` | The SHA-256, in hexadecimal, of the metric, the level and the element, and of the directory of the project in the repository when it is not the root |
| `severity` | `minor` beyond a warning threshold, `major` beyond an error one |
| `location.path` | The file, from the root of the repository, without `./` |
| `location.lines.begin` | The first line of the declaration, an integer |

Only the fields that GitLab documents are written; it ignores any other. `info`, `critical` and `blocker` are not used:
a threshold has two levels, and `critical` or `blocker` would put a long method above the findings of a security tool.

GitLab reads the issues one by one and stops at the first that does not keep to its schema. It compares the report of a
merge request with that of the target branch by the fingerprint alone, and of the issues of a pipeline that have the
same fingerprint, in one report or in several, it keeps one.

## What changes

- **`GitLabCodeQualityExporter`**, over `HotSpotIssues`, as the exporters of SARIF and SonarQube: the same issues in the
  same order, in English, without the accepted values and without the hot spots of packages, modules and the project.
- **Fingerprint.** The identity that SARIF already uses for its own (`method.cc|Method|p.C.m()`) moves to
  `HotSpotIssues.Issue`, with its hash, and both formats take it from there. The fingerprints of SARIF do not change.
  Lines and values are not part of it: an issue is the same when the code around it moves, and when its value goes from
  a warning to an error. For GitLab the directory of the project in the repository goes before the identity, unless it
  is the root: two projects of a repository, each with its job, can have elements of the same name, and GitLab has
  nothing like the `category` of code scanning to keep their reports apart.
- **Paths.** `SourceLocator#directoryInRepository` gives the directory of the project from the root of its repository,
  and the exporter puts it before the path of each place. `PsiSourceLocator` finds it: the search for the repository
  moves out of `FileLinks` into `RepositoryPath`, and both use it. Without a repository above the project the path is
  the one from the project, as in the other formats. The paths of SARIF and SonarQube do not change: their readers have
  an option for the base directory (`checkout_path`, `sonar.projectBaseDir`), and GitLab has none. (Later: those of
  SARIF did change. `checkout_path` is only for absolute paths, so GitHub looked for the files of a project in a
  subdirectory at the root of the repository.)
- **Command**: `--format codequality` and the extension `.codequality.json`, which goes before `.json` as the longest
  one. `gl-code-quality-report.json`, the name in the examples of GitLab, still is the plain JSON export: guessing the
  format from a whole name would surprise whoever uses it for something else. It needs `--format codequality`, which
  allows a single `--output`, so the examples use `metrics.codequality.json`: GitLab takes any name.
- **IDE**: a third layout for a JSON file in **Export Results...**, and the same extension.
- **Documentation**: `docs/issues-export.md`, the README (options and a job for `.gitlab-ci.yml`), the description of
  the plugin, `--help` and the changelog.

## Limits to document

- A run of `--changed-since` has only the hot spots of the changed files, so against the report of the target branch
  all the others would show as resolved: Code Quality needs the whole project in both.
- The comparison needs a report of the target branch: the job must run on it too.
- An element of the same name that appears in another module changes the fingerprint of the one there was, as the
  results then name both with their module. SARIF has the same limit.
- An issue whose value gets worse, or goes from a warning to an error, is not a new one for GitLab. The gate of the
  command is what fails the job then.

## Tests

- The fields and their types, the severities, the paths and the special characters; the order and the messages, equal to
  those of SonarQube.
- Unique fingerprints with several metrics for an element and with names repeated between modules and between the
  projects of a repository; the same when only the lines or the value change; those of SARIF as they were.
- `[]` without hot spots, without places and with every value accepted; no byte order mark.
- The path of a project at the root of the repository, in a subdirectory, in a linked worktree and without a repository.
- `.codequality.json`, `.sonar.json` and `.json` told apart in the command and in the IDE; the dialog offers the three.
- The command end to end, on the sample project, in a subdirectory of a repository.
