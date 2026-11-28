// Downloads the JDK 25 toolchain (build.gradle.kts) when no local JDK matches, e.g. on a fresh machine or a CI agent
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

rootProject.name = "stau-metro"
