pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Resona"

// `RESONA_SERVER_ONLY=1` skips the Android modules so the server can be built in a plain JVM
// environment (Docker, server CI) without an Android SDK installed.
val serverOnly = System.getenv("RESONA_SERVER_ONLY") == "1"

include(":core:model")
include(":core:provider")
include(":server:shared")
include(":server:scanner")
include(":server:metadata")
include(":server:lyrics")
include(":server:server")

if (!serverOnly) {
    include(":app")
    include(":core:designsystem")
    include(":core:player")
    include(":core:data")
    include(":core:sync")
}
