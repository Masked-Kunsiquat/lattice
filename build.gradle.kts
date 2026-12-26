import org.jetbrains.kotlin.gradle.tasks.KotlinCompilationTask

// Top-level build file where you can add configuration options common to all sub-projects/modules.
buildscript {
    dependencies {
        constraints {
            // AGP 9.5.3 brings Bouncy Castle 1.80.2 onto the build classpath (GHSA-9pwp-9qqc-pr26,
            // GHSA-qp49-qgx5-5m26, fixed in 1.85). Build-time only: nothing here ships in the APK.
            // Lint's own tool classpath gets the same pin in subprojects below. Drop both once
            // AGP's own version is past it.
            listOf("bcprov", "bcpkix", "bcutil").forEach { artifact ->
                classpath("org.bouncycastle:$artifact-jdk18on:1.87") {
                    because("AGP 9.5.3's 1.80.2 has open advisories")
                }
            }
            // Kover's HTML report renders through FreeMarker 2.3.32 (GHSA-27j2-h3m2-8237, a template path traversal): fixed in 2.3.35.
            // Build-time only, and its templates are Kover's own. Drop once Kover brings 2.3.35 or later.
            classpath("org.freemarker:freemarker:2.3.35") {
                because("Kover 0.9.11 brings 2.3.32, which has an open advisory")
            }
        }
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.android.kotlin.multiplatform.library) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.compose.multiplatform) apply false
    // Applied here for the merged report (koverHtmlReport, koverXmlReport, koverLog).
    alias(libs.plugins.kover)
    // Formats every module's Kotlin from here (spotlessApply, spotlessCheck).
    alias(libs.plugins.spotless)
}

// Aggregate iOS compile check for KMP modules (main sources for both iOS targets,
// test sources for the simulator). Wiring uses task paths (strings), so it is lazy
// and independent of project evaluation order.
val iosCompileCheck = tasks.register("iosCompileCheck") {
    group = "verification"
    description = "Compiles every Kotlin Multiplatform module for iOS (arm64 device + simulator)."
}

subprojects {
    val subproject = this
    // Same Bouncy Castle pin as the buildscript block, for AGP's per-module tool classpaths
    // (androidLintTool pulls it in through sdk-common).
    configurations.configureEach {
        resolutionStrategy.eachDependency {
            if (requested.group == "org.bouncycastle" && requested.name.endsWith("-jdk18on")) {
                useVersion("1.87")
                because("AGP 9.5.3's 1.80.2 has open advisories")
            }
        }
    }
    // Ignoring the answer of a function in a class marked @MustUseReturnValues is an error (#151): the
    // repositories report a failed save through theirs. `val _ = ...` says it is on purpose. Kotlin 2.5
    // has the check on by default. Not in tests, whose set-up may ignore an id.
    tasks.withType<KotlinCompilationTask<*>>().matching { "Test" !in it.name }.configureEach {
        compilerOptions.freeCompilerArgs.addAll(
            "-Xreturn-value-checker=check",
            "-Xwarning-level=RETURN_VALUE_NOT_USED:error",
            "-Xwarning-level=RETURN_VALUE_NOT_USED_COERCION:error",
        )
    }
    plugins.withId("org.jetbrains.kotlin.multiplatform") {
        iosCompileCheck.configure {
            dependsOn(
                "${subproject.path}:compileKotlinIosArm64",
                "${subproject.path}:compileKotlinIosSimulatorArm64",
                // Test sources too (simulator only: same sources, so one target is enough).
                "${subproject.path}:compileTestKotlinIosSimulatorArm64",
            )
        }
        // KMP makes no `test` task, so the root `./gradlew test` would skip these modules.
        tasks.register("test") {
            group = "verification"
            description = "Runs this module's Android host tests and JVM tests."
            dependsOn("testAndroidHostTest", "jvmTest")
        }
        // Coverage (#75): every KMP module measures its JVM tests, merged into the root report.
        pluginManager.apply("org.jetbrains.kotlinx.kover")
        rootProject.dependencies.add("kover", rootProject.dependencies.project(subproject.path))
    }
}

// Coverage is a report for finding untested code, never a gate: no verify rules.
kover {
    reports {
        filters {
            excludes {
                // Generated code: Room's DAO and database implementations, Compose resources
                // and lambdas, and the unicode61 tables made by tools/gen_index_chars.py.
                classes(
                    "*_Impl",
                    "*_Impl$*",
                    "*Constructor",
                    "*ComposableSingletons*",
                    "com.lattice.core.data.search.IndexChars*",
                )
                packages(
                    "*.generated.resources",
                    // Test fixtures that live in main source sets (inMemoryLatticeDatabase and friends).
                    "com.lattice.core.data.testing",
                    "com.lattice.core.data.db.testing",
                )
            }
        }
    }
}

// One formatter for all Kotlin (#152): `./gradlew spotlessApply` formats, CI runs `spotlessCheck`.
spotless {
    kotlin {
        target("*/src/**/*.kt", "*/*/src/**/*.kt")
        // Written by tools/gen_index_chars.py, never by hand.
        targetExclude("**/build/**", "**/IndexChars.kt")
        ktlint(libs.versions.ktlint.get())
    }
    kotlinGradle {
        target("*.gradle.kts", "*/*.gradle.kts", "*/*/*.gradle.kts")
        ktlint(libs.versions.ktlint.get())
    }
}
