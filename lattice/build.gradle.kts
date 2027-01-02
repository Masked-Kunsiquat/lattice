// Stands for Lattice as a whole: `./gradlew -p lattice test` runs Lattice's modules and, through the tasks below,
// the shared ones it is built from.
listOf("test", "lint", "iosCompileCheck").forEach { check ->
    tasks.register(check) {
        group = "verification"
        description = "Runs $check in the shared modules Lattice uses."
        dependsOn(
            listOf(":shared:base", ":shared:backup", ":shared:ui", ":shared:meaning", ":shared:nano:core", ":shared:nano:mlkit", ":shared:nano:lab").map {
                "$it:$check"
            },
        )
    }
}
