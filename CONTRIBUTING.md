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

- Everything in the repository is in English: code, comments, docs and commit messages. The exceptions are the Spanish
  [texts of the plugin](#the-texts-of-the-plugin), in the `_es` files.
- A commit message is one sentence saying what is now done.
- Keep the MetricsReloaded attribution in `NOTICE` and `LICENSE`; never remove it.
- The repository is public: no internal links, credentials or machine-specific paths.
- Add an entry under Unreleased in `CHANGELOG.md` for user-visible changes. The changelog is read by users: say
  what changed in one or two lines, without implementation details, and fold small fixes into a "Minor UI fixes" or
  "Other minor fixes" entry.
- Plans go in `docs/plans/` as `YYYY-MM-DD-topic.md`.

## The texts of the plugin

The plugin speaks English and Spanish. The texts are in `src/main/resources`:

| File | What it has |
|---|---|
| `messages/MetroBundle.properties` | The interface, the messages and the output of the CI command |
| `messages/MetricNamesBundle.properties` | The names and the abbreviations of the metrics |
| `messages/MetricHelpBundle.properties` | The help of the metrics and of the built-in profiles |
| `inspectionDescriptions/StauMetroThreshold.html` | The description of the inspection |

Each file has its Spanish twin, with `_es` before the extension. Change both languages in the same pull request. Write
the Spanish from the idea, not word for word, and address the reader as *tú*.

### The shape of each text

- **An action** is a verb and its object in Title Case. It ends in `...` only if it opens a dialog that asks for
  something.
- **The description of an action** is one sentence of about 15 words that says what the button does.
- **A message** says what happened. A second sentence says what to do, with the exact name of the action or option.
- **A note under an option** starts with what the option does. Where it is stored and the exceptions come after.
- **Any text** has one idea in each sentence, and no sentence over 35 words.

The help of a metric has these fields, as `concept.<id>.<field>`. The first two are required. Leave out any other that
has nothing to say.

| Field | What it says |
|---|---|
| `summary` | What the metric is, in one sentence of at most 160 characters, on one line, with no markup but `<code>`. It is also the tooltip of the column and the rule in the SARIF and SonarQube exports |
| `description` | The counting rule: what adds, and how |
| `details` | What is not counted, how nested code counts, the limits, and the cases without a value. Each paragraph opens with a short label in `<b>` |
| `kotlin` | The rules that are only about Kotlin code |
| `interpretation` | Whether a value is bad: what each threshold means and where its number comes from |
| `action` | What to do about a bad value, in the imperative |
| `purpose` | Why the number matters |

- In the other fields, a line break (`\n`) starts a new paragraph. The markup allowed in them is `<code>`, `<b>`, `<i>`,
  `<ul><li>` and links.
- A link to another metric has its id and its exact name: `<a href="metric:method.cc">Cyclomatic Complexity</a>`.
- Both languages have the same code fragments and the same numbers.

### One word for each thing

| Write | Not | In Spanish |
|---|---|---|
| hot spot | element with problems | punto caliente |
| threshold | limit | umbral |
| beyond a threshold | exceeds, over the limit | rebasa un umbral, fuera de umbral |
| warning, error | in warning, in error | aviso, error |
| accepted value | ignored, suppressed | valor aceptado |
| exclude from the metrics, include again | ignore, measure again | excluir de las métricas, volver a incluir |
| project baseline (`.idea/stau-metro-baseline.xml`) | baseline, for a `.met` file | línea base del proyecto |
| snapshot (a `.met` file) | baseline | instantánea |
| run | analysis | ejecución |
| calculate, measure | analyze, compute | calcular, medir |
| built-in profile | prebuilt or system profile | perfil incluido |
| measurement options | measurement settings | opciones de medición |
| production code | product code | código de producción |
| directory | folder, except in the Project view | directorio |

English has US spelling. A percentage is `33%` in English and `33 %` in Spanish, where the texts of `MetroBundle` have a
no-break space before the sign. In a sentence it has only the decimals it needs, `33%` or `5.3%`; in the cells of a
table, always two, so that the column can be read down.

### The tests that check them

- `BundleParityTest`: both languages have the same keys and placeholders, and neither has the words to avoid.
- `BundleKeysTest`: the code and `plugin.xml` ask only for texts that `MetroBundle` has, and it has no others.
- `MetricCatalogCompletenessTest`: every metric has its texts, with valid markup and links.
- `MetricHelpRendererTest`: how the help is put together.
- `MetricMetadataReferenceTest`: the names and the abbreviations of the metrics, in both languages. After a change on
  purpose, run it with `-PregenerateMetricReference=true` and review the diff of
  `src/test/resources/metric-metadata-reference.txt`.

```sh
./gradlew test --tests "*BundleParityTest" --tests "*BundleKeysTest" --tests "*MetricCatalogCompletenessTest" \
  --tests "*MetricHelpRendererTest" --tests "*MetricMetadataReferenceTest"
```

## Testing without Kotlin

To check the plugin with the Kotlin plugin disabled, run `tools/kotlin-off/run-without-kotlin.sh`
(see `tools/kotlin-off/demo/README.md`).

## Reporting problems

Use the issue templates: bug report or feature request.
