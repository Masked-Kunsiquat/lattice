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

include(":lattice:app")
include(":lattice:architecture")
include(":lattice:core:ai")
include(":lattice:core:data")
include(":lattice:core:sample")
include(":lattice:core:ui")
include(":lattice:features:insights")
include(":lattice:features:journal")
include(":lattice:features:people")
include(":lattice:features:settings")
include(":lattice:shared")

include(":hangr:app")
include(":hangr:architecture")
include(":hangr:core:data")
include(":hangr:core:ui")
include(":hangr:features:wardrobe")
include(":hangr:features:outfits")
include(":hangr:features:stats")
include(":hangr:features:settings")
include(":hangr:features:recommendations")
include(":hangr:features:chat")
include(":hangr:shared")
include(":hangr:platform:gms")
include(":hangr:tools:demo-backup")

// In both apps.
include(":shared:base")
include(":shared:backup")
include(":shared:ui")
include(":shared:meaning")
include(":shared:nano:core")
include(":shared:nano:mlkit")
include(":shared:nano:lab")
