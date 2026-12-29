# Ideas for later

Features that were talked about and do not exist, as of 29 December 2026, after 0.2.0 and the details of the results
(MTR-201). None is planned for a version. The first one has enough detail to start from; the others are a list, in the
order in which they seem worth doing.

## 1. The default profile of the team

### Problem

A team can already share a profile: it is in `.idea/stau-metro-profiles.xml`, under version control. But sharing a
profile does not make anyone use it:

- **In the IDE**, each person has to select it. The selection is a setting of the IDE (`StauMetroConfig`), not of the
  project. Whoever does not select it keeps the last profile they used, or the **Quick health check**.
- **In the CI command**, the job has to name it with `--profile`. Without it, the command uses `quick-health-check`.

So two people can see different warnings for the same code, and a build can fail for a value that the IDE never showed.

### What it would do

Someone marks a profile as the one of the project and commits the file. From then on, whoever opens the project measures
with that profile without setting anything up: the hints and the threshold inspection of the editor, **Calculate
Metrics**, the tab **Current File** and the CI command without `--profile`.

A project without a default profile works as now.

### Order in which a profile would be chosen

1. The one asked for: `--profile` in the command, or the one that the person selects in this project.
2. The default one of the project.
3. What is used now: the last one selected in the IDE, or the **Quick health check**.

### Where to start in the code

- `MetricsProfileRepository#getSelectedProfile(Project)` decides the profile of a project, and almost everything asks
  it: the editor (`ProfileLimits`), the actions that calculate, the dialogs and the MCP tool that explains a value.
- The selection is one for the whole IDE (`selected`, and `selectedProfile` in `StauMetroConfig`). A choice of the
  person that holds only in one project needs a place of its own, such as the workspace file of the project.
- `ThresholdInspection#lastUsedLabel` asks for the selection without a project, so its text would not know about the
  default one.
- `CommandOptions.DEFAULT_PROFILE` is the profile without `--profile`, and `ProfileArgument` finds the one that it
  names. The project profiles are known only once the project is open.
- `SetUpCiDialog` writes the `--profile` of the job. With a default profile, the job would not need it.

### To decide

- **Whoever had already selected another profile.** Proposed: the default one of the project applies, each person can
  change it for themselves in that project, and the interface says that the profile is not the one of the team, with a
  link to go back to it.
- **Where to keep it.** An attribute in `stau-metro-profiles.xml` is next to the profiles, but that file goes when there
  are no project profiles, and the default one could be an included profile. In `stau-metro-run.xml` it would be with
  the other settings of a run, but a version that does not know an option of that file does not write it any more, and
  the command warns.
- **People with an older version** of the plugin in the same project. Check that 0.2.0 does not lose the new data when
  it saves the file.
- **A default profile that is not there**, as when it was deleted or renamed: the IDE should say so and go on with the
  usual one. The command should fail, because a build that measures with other thresholds passes for no reason.
- **Builds that run without `--profile`** would change their profile when the project gets a default one. The changelog
  has to say it.

## 2. Accepted values that follow a rename

An acceptance of `.idea/stau-metro-baseline.xml` names its element, such as `com.acme.Parser.parse(String)`. When the
class or the method is renamed or moved, the acceptance no longer matches and the value is a hot spot again. A
refactoring of the IDE could update the file. A rename made outside the IDE could only be guessed.

## 3. Results after a restart

After a restart, the results have to be calculated again. The history (`RunHistory`) keeps the values of the runs, but
only **Compare** and **Evolution...** use them: they do not come back as the results of the tool window.

## 4. Export of a comparison

When the results are compared with another run, the export has only the current values, and its dialog says so
(`export.comparison.note`). What changed between the two runs cannot be shared.

## Others

- **Complexity with coverage** (the CRAP index): shows the complex code that has no tests.
- **Evolution in the CI**: the history of the project is only in the IDE of each person.
- **A GitHub action** to use in one line. **Set Up Continuous Integration...** already covers a good part.
- **Charts in Android Studio**, which does not have the charts module of the platform. The map does not need it.
- **Kotest tests defined in factories**, which the test metrics do not count.
- **More numbers with a detail**, as MTR-201 did for cycles, cohesion, response and coupling: dependencies and
  dependents, access to foreign data, the maximums and averages of a class, the maintainability index, the depth of
  inheritance and the design smells.

Of less interest: metrics defined with a formula, how the knowledge of the code is shared among its authors, and Qodana.

## Waiting for a decision

- **The rows of the Summary**: a design with the name of the class first and its package after it, in gray. It changes
  the look of the Summary quite a lot, so it needs a sketch first.
- **What some metrics count** in rare cases: see the end of "Audit of the metrics" in
  [Ease of use](2026-12-26-ease-of-use.md).

## Not tried yet

- The plugin with a screen reader.
- The jobs that the CI assistant writes, in the real GitHub and GitLab. They ran in local containers.
