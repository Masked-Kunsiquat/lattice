pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

@Suppress("UnstableApiUsage")
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Lattice"
include(":app")
include(":architecture")
include(":core:ai")
include(":core:data")
include(":core:sample")
include(":core:ui")
include(":features:insights")
include(":features:journal")
include(":features:people")
include(":features:settings")
include(":shared")
