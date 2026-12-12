# Contributing to Stau Metro

Thanks for your interest. Requirements and build commands are in the README, section
[Building and testing](README.md#building-and-testing).

Continuous integration runs the following on every pull request, once for each platform line (262, the default, and
263):

```sh
./gradlew buildPlugin test cliRefreshTest verifyPlugin
./gradlew buildPlugin test cliRefreshTest verifyPlugin -PplatformLine=263
```

`cliRefreshTest` checks the CI command and `verifyPlugin` runs the Plugin Verifier, which downloads the IDEs it checks
against. At the very least, before opening a pull request run `./gradlew buildPlugin test` on both lines; a change to
`src/main/java/stau/metro/cli` or to the run pipeline also needs `cliRefreshTest`, and one to the plugin descriptor or
the platform APIs it uses needs `verifyPlugin`.

## Conventions

- Everything in the repository is in English: code, comments, docs and commit messages.
- A commit message is one sentence saying what is now done.
- Keep the MetricsReloaded attribution in `NOTICE` and `LICENSE`; never remove it.
- The repository is public: no internal links, credentials or machine-specific paths.
- Add an entry under Unreleased in `CHANGELOG.md` for user-visible changes. The changelog is read by users: say
  what changed in one or two lines, without implementation details, and fold small fixes into a "Minor UI fixes" or
  "Other minor fixes" entry.
- Plans go in `docs/plans/` as `YYYY-MM-DD-topic.md`.

## Testing without Kotlin

To check the plugin with the Kotlin plugin disabled, run `tools/kotlin-off/run-without-kotlin.sh`
(see `tools/kotlin-off/demo/README.md`).

## Reporting problems

Use the issue templates: bug report or feature request.
