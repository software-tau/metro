package stau.metro.profile;

/// Where a profile comes from, and so where it is saved.
public enum ProfileOrigin {
    /// Defined by a metric provider; read-only.
    PREBUILT,
    /// A file of its own in the configuration of the IDE, for one person.
    IDE,
    /// In `.idea/stau-metro-profiles.xml` of a project, shared by everyone who opens it ([ProjectProfiles]).
    PROJECT
}
