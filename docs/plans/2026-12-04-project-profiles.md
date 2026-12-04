# Project profiles, and import and export of a profile

## Problem

A user profile lives in the configuration of the IDE of each person (`stau-metro-profiles/<name>.xml`): two members of
a team see different warnings for the same code, and a CI job cannot use the profile of the team. A profile can also
not be moved to another machine or project except by copying its file by hand.

## Origins

A profile has one of three origins:

| Origin | Where it lives | Editable |
|---|---|---|
| Prebuilt | defined by the metric providers | no (read-only, MTR-67) |
| IDE | `stau-metro-profiles/<name>.xml` in the IDE configuration, as before | yes |
| Project | `.idea/stau-metro-profiles.xml` of the project | yes |

`ProfileOrigin` names them; `MetricsProfile#getOrigin` answers for a profile. A project profile knows the project
store (`ProjectProfiles`) that holds it.

## Storage of the project profiles

`ProjectProfiles` is a project service and a `PersistentStateComponent<Element>` with
`@State(name = "StauMetroProfiles", storages = @Storage("stau-metro-profiles.xml"))`: the platform writes it to
`.idea/stau-metro-profiles.xml` (in the `.ipr` of a file-based project), reloads it when the file changes on disk (a
`git pull`), and deletes the file when there are no project profiles. Using the platform storage rather than writing
the file ourselves keeps the external-change reload and the VCS integration for free. A configurable file at the root
of the repository was considered and left out: `.idea/` is where IntelliJ shares project settings, and one place is
easier to explain.

The file is meant to be reviewed in diffs:

```xml
<project version="4">
  <component name="StauMetroProfiles" formatVersion="1">
    <METRICS_PROFILE name="Team">
      <METRIC metricId="class.loc" enabled="true" warnAbove="300.0" />
      <METRIC metricId="method.cc" enabled="true" warnAbove="10.0" errorAbove="20.0" />
    </METRICS_PROFILE>
  </component>
</project>
```

- the profiles are sorted by name, and the metrics of each by id, whatever the language of the plugin;
- a metric that is disabled and inherits its four thresholds is left out: it is what a profile gives a metric it does
  not list, so nothing is lost, and the file shows only what the team chose;
- the elements are those of the IDE profile files (`METRICS_PROFILE`, `METRIC` and its attributes), so a profile can
  move between the two without conversion;
- `formatVersion` is 1. A file of a newer format is read as far as it can be, and a warning is logged.

The state that `getState` returns is the one saved last, not the live profiles: the profile dialog edits profiles in
place until Apply, and a background save of the platform must not write edits that Cancel will undo. Each save of a
project profile (Apply, the threshold editor of the results) updates that saved state and asks the platform to save
the project soon (`SaveAndSyncHandler#scheduleProjectSave`).

### Unknown metrics

A project profile that names metrics no provider offers now (Kotlin metrics with the Kotlin plugin disabled, a newer
version of Stau Metro) keeps their elements apart, as IDE profiles already do (`MetricsProfile#unloaded`), and writes
them back unchanged when it is saved.

## Same names

An IDE profile and a project profile may have the same name. They are told apart by:

- the lists of profiles: the IDE one is followed by "(IDE)", the project one by "(project)";
- `MetricsProfile#equals`, which takes the origin into account, so a combo box does not confuse them;
- the key of the table layout (MTR-38): `user:<name>` for the IDE one, `project:<name>` for the project one;
- the key of the threshold inspection (MTR-90): `<name>` and `project:<name>`;
- the lookup of the current version of a profile (`MetricsProfileRepository#currentVersionOf`), which the results
  view, Repeat Last Calculation and the profile dialog use after a reload.

Within one origin, names stay unique ignoring case.

## Selection

The selected profile stays an application setting, with a new flag for a project profile. A project profile selected
in one project is the selection in that project only: another project uses its own project profile of that name if
it has one, else the Quick health check. `getSelectedProfile(Project)` resolves this; the editor and Calculate
Metrics pass their project. Closing a project forgets its profiles as the selection so that they do not keep the
project alive.

## Profile dialog

- The **Add** menu has a section for the IDE and one for the project, each with **Copy of Current Profile**, **Blank
  Profile** and **Import from File...**. Copying the shown profile into the other section is how a profile moves
  between the IDE and the project.
- **Export...** writes the shown profile, of any origin, to a file.
- **Delete** deletes an IDE or a project profile.

## Import and export file

One `METRICS_PROFILE` element with a `formatVersion` attribute (1), in the same layout as the project file (sorted,
default metrics left out). Import accepts:

- an export file of format 1;
- an IDE profile file, which has no `formatVersion`;

and refuses a file that is not a profile, or that has a newer format version, with a message that says so. The
imported profile keeps the metrics it names that no provider offers. Its name is the one in the file, or the next
free one in the chosen origin, and the user can change it.

## Tests

- `ProjectProfilesTest`: writing (sorted, default metrics left out, version, stable output, only saved edits),
  reading, unknown metrics kept, delete, copy between IDE and project, same-name IDE and project profiles (lookup,
  layout, selection).
- `ProjectProfilesFileTest` (heavy, directory-based project): the profile ends up in `.idea/stau-metro-profiles.xml`.
- `ProfileTransferTest`: export and import, IDE profile files, unknown metrics, newer and invalid formats.
- Renderer and dialog tests for the origins.
