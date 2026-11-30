# Stau Metro

IntelliJ IDEA plugin that calculates code metrics (Java and Kotlin) and shows them in a tool window. Apache 2.0,
based on MetricsReloaded and rewritten in a clean room. Public repository.

## Build and test

Requirements and all commands are in the README, section
[Building and testing](README.md#building-and-testing). The usual ones:

```sh
./gradlew buildPlugin test           # plugin for the 2026.2 line (262), plus unit and platform tests
./gradlew buildPlugin test -PplatformLine=263   # same for 2026.3 and later
```

To check the plugin with the Kotlin plugin disabled, run `tools/kotlin-off/run-without-kotlin.sh`
(see `tools/kotlin-off/demo/README.md`).

## Conventions

- Keep the MetricsReloaded attribution in `NOTICE` and `LICENSE`; never remove it.
- Everything versioned here is public and in English: code, comments, docs and commit messages. No internal
  links, credentials or machine-specific paths.
- Commit messages are one sentence saying what is now done.

## Plans

Write plans in `docs/plans/` as `YYYY-MM-DD-topic.md`.
