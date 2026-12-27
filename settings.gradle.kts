pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "LilyPadNotes"
include(":core", ":app")

// The library shared with FrogTick and HopMap, checked out next to this folder (or next to a parent of it).
// -PpondKitDir=... builds against another copy of it.
includeBuild(
    providers.gradleProperty("pondKitDir").orNull?.let { File(it) } ?: generateSequence(rootDir.parentFile) { it.parentFile }.map { File(it, "pond-kit") }.firstOrNull { it.isDirectory }
        ?: error("pond-kit not found next to LilyPad Notes"),
)
