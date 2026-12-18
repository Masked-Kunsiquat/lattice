import org.gradle.api.tasks.PathSensitivity
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.compose)
    // KMP Android libraries only create lint tasks for main code when this plugin is applied.
    alias(libs.plugins.android.lint)
}

kotlin {
    android {
        namespace = "com.lattice.core.ui"
        compileSdk {
            version = release(libs.versions.compileSdk.get().toInt()) {
                minorApiLevel = libs.versions.compileSdkMinor.get().toInt()
            }
        }
        minSdk = libs.versions.minSdk.get().toInt()

        withHostTestBuilder {}

        // Packs the Compose resources (composeResources/) into the Android build.
        androidResources { enable = true }

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        commonMain.dependencies {
            // Face is the mood vocabulary MoodFaces renders.
            implementation(project(":core:data"))

            implementation(libs.compose.mp.runtime)
            implementation(libs.compose.mp.foundation)
            implementation(libs.compose.mp.ui)
            implementation(libs.compose.mp.material3)
            implementation(libs.compose.mp.components.resources)

            implementation(project.dependencies.platform(libs.koin.bom))
            implementation(libs.koin.core)
            implementation(libs.koin.compose.viewmodel)

            // Photos are decrypted in memory and handed to Coil; coil-compose only, no coil-network module.
            // api: PhotoImage's public signature takes Coil's ImageLoader (Kotlin 2.5 checks callers see it).
            api(libs.coil.compose)
            implementation(libs.kotlinx.coroutines.core)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            // Headless Compose UI tests (runComposeUiTest) on the desktop JVM.
            implementation(libs.compose.mp.ui.test)
            // Compose 1.13 publishes desktop binaries for every OS in ui itself (replaces compose.desktop.currentOs).
            implementation(libs.compose.mp.ui)
            implementation(libs.kotlinx.coroutines.swing)
        }
        androidMain.dependencies {
            implementation(libs.androidx.core.ktx)
        }
    }
}

// Screen text lives in src/commonMain/composeResources/values/strings.xml.
compose.resources {
    packageOfResClass = "com.lattice.core.ui.resources"
    publicResClass = false
}

// KMP creates no `test` task here, so the root `./gradlew test` would skip core/ui.
// This lifecycle task runs the Android host tests and the JVM tests.
tasks.register("test") {
    group = "verification"
    description = "Runs core/ui's Android host tests and JVM tests."
    dependsOn("testAndroidHostTest", "jvmTest")
}

// LatticeIconsTest.noControlIsAGlyph reads every module's screen code and strings (#123): make them inputs,
// so an edit in a feature module re-runs it instead of reusing core/ui's last result.
val screenSources = rootProject.layout.projectDirectory.asFileTree.matching {
    include("features/*/src/*/kotlin/**/*.kt", "core/*/src/*/kotlin/**/*.kt", "shared/src/*/kotlin/**/*.kt", "app/src/*/kotlin/**/*.kt")
    include("**/src/*/composeResources/values/strings.xml", "app/src/*/res/values/strings.xml")
    exclude("**/build/**", "**/*Test/**")
}
tasks.named<Test>("jvmTest") {
    inputs.files(screenSources).withPropertyName("screenSources").withPathSensitivity(PathSensitivity.RELATIVE)
}
